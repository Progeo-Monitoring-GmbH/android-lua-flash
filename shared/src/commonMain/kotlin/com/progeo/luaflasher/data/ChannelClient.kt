package com.progeo.luaflasher.data

import com.progeo.lang.tr
import com.progeo.luaflasher.core.BundleException
import com.progeo.luaflasher.core.SignatureException
import com.progeo.luaflasher.core.bundle.ChannelBundle
import com.progeo.luaflasher.core.bundle.ChannelFile
import com.progeo.luaflasher.core.bundle.ChannelParser
import com.progeo.luaflasher.core.bundle.SignatureVerifier
import com.progeo.luaflasher.platform.readBytes
import com.progeo.luaflasher.platform.readText
import com.progeo.luaflasher.platform.sizeOf
import com.progeo.luaflasher.platform.writeBytes
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path

class NetworkException(detail: String, cause: Throwable? = null) :
    com.progeo.luaflasher.core.FlasherException(
        tr(
            "The release server cannot be reached. Check the network and retry.",
            "Der Release-Server ist nicht erreichbar. Prüf das Netzwerk und versuch es erneut.",
        ),
        detail,
        cause,
    )

sealed interface ChannelResult {
    data class Published(val channel: ChannelFile) : ChannelResult

    /** The server answers 404: nothing released into this channel yet. */
    data object NotPublished : ChannelResult
}

/** Read-only access to the release server's firmware directory (PLAN.md section 3). */
class ChannelClient(
    http: HttpClient,
    private val verifier: SignatureVerifier,
    private val fs: FileSystem,
    private val cacheDir: Path,
) {
    private val release = ReleaseHttp(http)

    init {
        fs.createDirectories(cacheDir)
    }

    /** Fetches and verifies the channel file **before** parsing it; caches the verified bytes. */
    suspend fun fetch(baseUrl: String, channel: String): ChannelResult = withContext(Dispatchers.IO) {
        val body = release.get(baseUrl, "versions/$channel") ?: return@withContext ChannelResult.NotPublished
        val sig = release.get(baseUrl, "versions/$channel.sig") ?: throw SignatureException("channel $channel has no signature")
        verifier.verify(body, sig.decodeToString(), "channel $channel")
        val parsed = ChannelParser.parse(body)
        if (parsed.channel != channel) {
            throw BundleException(
                tr("The release list is damaged.", "Die Release-Liste ist beschädigt."),
                "asked for $channel, got ${parsed.channel}",
            )
        }
        fs.writeBytes(cacheDir / "$channel.json", body)
        fs.writeBytes(cacheDir / "$channel.json.sig", sig)
        ChannelResult.Published(parsed)
    }

    /** The last verified channel file (checked again), for offline use. */
    fun cached(channel: String): ChannelFile? = runCatching {
        val body = fs.readBytes(cacheDir / "$channel.json")
        verifier.verify(body, fs.readText(cacheDir / "$channel.json.sig"), "cached channel")
        ChannelParser.parse(body)
    }.getOrNull()

    fun clearCache(channel: String) {
        fs.delete(cacheDir / "$channel.json", mustExist = false)
        fs.delete(cacheDir / "$channel.json.sig", mustExist = false)
    }

    /**
     * Downloads a bundle into [target] with resume (`Range`), then checks size and SHA-256
     * from the channel and the zip signature. Any failure deletes the download.
     * Returns the signing key ID.
     */
    suspend fun downloadBundle(
        baseUrl: String,
        entry: ChannelBundle,
        target: Path,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): String = withContext(Dispatchers.IO) {
        target.parent?.let(fs::createDirectories)
        if (fs.sizeOf(target) > entry.size) fs.delete(target, mustExist = false)
        try {
            if (fs.sizeOf(target) < entry.size) {
                release.download(resolveUrl(baseUrl, entry.url), fs, target, limit = entry.size, resume = true) { onProgress(it, entry.size) }
            }
            val size = fs.sizeOf(target)
            if (size != entry.size) throw SignatureException("bundle ${entry.id}: size $size, expected ${entry.size}")
            val sha = fs.sha256Hex(target)
            if (!sha.equals(entry.sha256, ignoreCase = true)) throw SignatureException("bundle ${entry.id}: SHA-256 mismatch")
            val sig = release.get(baseUrl, entry.sigUrl) ?: throw SignatureException("bundle ${entry.id}: no signature on the server")
            verifier.verify(fs.readBytes(target), sig.decodeToString(), "bundle ${entry.id}")
        } catch (e: NetworkException) {
            throw e // keep the partial file for resume
        } catch (e: Exception) {
            fs.delete(target, mustExist = false)
            throw e
        }
    }
}
