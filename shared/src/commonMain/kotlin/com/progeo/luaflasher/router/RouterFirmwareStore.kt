package com.progeo.luaflasher.router

import com.progeo.luaflasher.core.SignatureException
import com.progeo.luaflasher.core.bundle.SignatureVerifier
import com.progeo.luaflasher.data.ReleaseHttp
import com.progeo.luaflasher.data.resolveUrl
import com.progeo.luaflasher.data.sha256Hex
import com.progeo.luaflasher.platform.children
import com.progeo.luaflasher.platform.isFile
import com.progeo.luaflasher.platform.readBytes
import com.progeo.luaflasher.platform.readText
import com.progeo.luaflasher.platform.sizeOf
import com.progeo.luaflasher.platform.writeBytes
import io.ktor.client.HttpClient
import com.progeo.teltonika.firmware.FirmwareChannel
import com.progeo.teltonika.firmware.FirmwareImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path

/**
 * Router firmware from our release server: `routers/channel.json` + `.sig` under the firmware
 * base URL, signed with the same keys as the bundle channel. The signature covers each image's
 * size and SHA-256, so a downloaded image is genuine when both match. Images are kept for
 * offline use; only approved ones are kept after a sync.
 */
class RouterFirmwareStore(
    http: HttpClient,
    private val verifier: SignatureVerifier,
    private val fs: FileSystem,
    private val dir: Path,
) {
    private val release = ReleaseHttp(http)

    private val _channel = MutableStateFlow<FirmwareChannel?>(null)
    val channel: StateFlow<FirmwareChannel?> = _channel.asStateFlow()

    init {
        fs.createDirectories(dir)
    }

    private val channelFile get() = dir / "channel.json"
    private val sigFile get() = dir / "channel.json.sig"

    /** The last verified channel (checked again). */
    fun loadCached() {
        _channel.value = runCatching {
            val body = fs.readBytes(channelFile)
            verifier.verify(body, fs.readText(sigFile), "router firmware channel")
            FirmwareChannel.parse(body)
        }.getOrNull()
    }

    /** Fetches and verifies the channel; null if nothing is published (404). */
    suspend fun sync(baseUrl: String): FirmwareChannel? = withContext(Dispatchers.IO) {
        val body = release.get(baseUrl, CHANNEL) ?: return@withContext null
        val sig = release.get(baseUrl, "$CHANNEL.sig") ?: throw SignatureException("router firmware channel has no signature")
        verifier.verify(body, sig.decodeToString(), "router firmware channel")
        val parsed = FirmwareChannel.parse(body)
        fs.writeBytes(channelFile, body)
        fs.writeBytes(sigFile, sig)
        _channel.value = parsed
        parsed
    }

    fun file(image: FirmwareImage): Path = dir / (image.id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".bin")

    fun isDownloaded(image: FirmwareImage) = file(image).let { fs.isFile(it) && fs.sizeOf(it) == image.size }

    /** Downloads [image] (unless it is here already) and checks size and SHA-256. */
    suspend fun download(baseUrl: String, image: FirmwareImage, onProgress: (Long, Long) -> Unit = { _, _ -> }): Path =
        withContext(Dispatchers.IO) {
            val target = file(image)
            if (isDownloaded(image) && fs.sha256Hex(target).equals(image.sha256, ignoreCase = true)) return@withContext target
            val part = dir / (target.name + ".part")
            try {
                release.download(resolveUrl(baseUrl, image.url), fs, part, limit = image.size) { onProgress(it, image.size) }
                val size = fs.sizeOf(part)
                if (size != image.size) throw SignatureException("firmware ${image.id}: size $size, expected ${image.size}")
                if (!fs.sha256Hex(part).equals(image.sha256, ignoreCase = true)) throw SignatureException("firmware ${image.id}: SHA-256 mismatch")
                fs.delete(target, mustExist = false)
                fs.atomicMove(part, target)
                target
            } catch (e: Exception) {
                fs.delete(part, mustExist = false)
                throw e
            }
        }

    /** Deletes images that are no longer approved for any model. */
    fun prune() {
        val keep = _channel.value?.approved?.map { it.image }?.toSet() ?: return
        val images = _channel.value?.images.orEmpty().filter { it.id in keep }.map { file(it).name }.toSet()
        fs.children(dir).filter { it.name.endsWith(".bin") && it.name !in images }.forEach { fs.delete(it, mustExist = false) }
    }

    companion object {
        const val CHANNEL = "routers/channel.json"
    }
}
