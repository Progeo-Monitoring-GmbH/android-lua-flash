package com.progeo.luaflasher.m5

import com.progeo.lang.tr
import com.progeo.luaflasher.core.FlasherException
import com.progeo.luaflasher.core.SignatureException
import com.progeo.luaflasher.core.bundle.SignatureVerifier
import com.progeo.luaflasher.core.io.sha256Hex
import com.progeo.luaflasher.data.ReleaseHttp
import com.progeo.luaflasher.data.resolveUrl
import com.progeo.luaflasher.platform.children
import com.progeo.luaflasher.platform.isFile
import com.progeo.luaflasher.platform.readBytes
import com.progeo.luaflasher.platform.readText
import com.progeo.luaflasher.platform.writeBytes
import com.progeo.luaflasher.platform.writeText
import io.ktor.client.HttpClient
import com.progeo.luaflasher.core.m5.M5Bundle
import com.progeo.luaflasher.core.m5.M5Bundles
import com.progeo.luaflasher.core.m5.M5Channel
import com.progeo.luaflasher.core.m5.M5ChannelBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path

data class M5FirmwareState(
    /** Last verified channel (server or cache). */
    val channel: M5Channel? = null,
    /** Bundle IDs on the phone. */
    val downloaded: Set<String> = emptySet(),
    val notPublished: Boolean = false,
    val running: Boolean = false,
    val downloading: String? = null,
    val progress: Float = 0f,
    val error: String? = null,
    /** The channel needs a newer app. */
    val appTooOld: Boolean = false,
)

/**
 * M5Stack firmware releases from the release server: `versions/mstack` + `.sig` under the firmware
 * base URL (published by the m5-stack CI, same signing keys as the LUA_WLAN channels). Each release
 * zip is kept with its signature; both are checked again whenever a release is opened, so a file on
 * the phone is never trusted on its own. Keeps the latest and two more.
 */
class M5FirmwareStore(
    http: HttpClient,
    private val verifier: SignatureVerifier,
    private val fs: FileSystem,
    private val dir: Path,
    private val appVersionCode: Int,
) {
    private val release = ReleaseHttp(http)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(M5FirmwareState())
    val state: StateFlow<M5FirmwareState> = _state.asStateFlow()

    init {
        fs.createDirectories(dir)
    }

    private val channelFile get() = dir / "channel.json"
    private val channelSig get() = dir / "channel.json.sig"
    private fun zip(id: String) = dir / (safe(id) + ".zip")
    private fun sig(id: String) = dir / (safe(id) + ".zip.sig")
    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    fun loadCached() {
        val channel = runCatching {
            val body = fs.readBytes(channelFile)
            verifier.verify(body, fs.readText(channelSig), "M5 channel")
            M5Bundles.parseChannel(body)
        }.getOrNull()
        _state.update { it.copy(channel = channel, downloaded = onPhone(), appTooOld = channel.tooNew()) }
    }

    private fun M5Channel?.tooNew() = this != null && minAppVersion > appVersionCode

    private fun onPhone(): Set<String> =
        fs.children(dir).filter { it.name.endsWith(".zip") }
            .filter { fs.isFile(dir / (it.name + ".sig")) }
            .map { it.name.removeSuffix(".zip") }.toSet()

    fun isDownloaded(id: String) = fs.isFile(zip(id)) && fs.isFile(sig(id))

    /** Fetches the channel and downloads `latest` if it is missing. Failures land in [state]. */
    suspend fun sync(baseUrl: String): Result<Unit> = mutex.withLock {
        _state.update { it.copy(running = true, error = null) }
        try {
            val body = release.get(baseUrl, "versions/${M5Bundles.CHANNEL}")
            if (body == null) {
                fs.delete(channelFile, mustExist = false)
                fs.delete(channelSig, mustExist = false)
                _state.update { it.copy(channel = null, notPublished = true) }
                return@withLock Result.success(Unit)
            }
            val sigText = release.get(baseUrl, "versions/${M5Bundles.CHANNEL}.sig") ?: throw SignatureException("M5 channel has no signature")
            verifier.verify(body, sigText.decodeToString(), "M5 channel")
            val channel = M5Bundles.parseChannel(body)
            if (channel.channel != M5Bundles.CHANNEL) throw SignatureException("asked for ${M5Bundles.CHANNEL}, got ${channel.channel}")
            fs.writeBytes(channelFile, body)
            fs.writeBytes(channelSig, sigText)
            _state.update { it.copy(channel = channel, notPublished = false, appTooOld = channel.tooNew()) }
            val latest = channel.latestBundle
            if (latest != null && !channel.tooNew() && !isDownloaded(latest.id)) fetch(baseUrl, latest)
            prune(channel)
            Result.success(Unit)
        } catch (e: FlasherException) {
            _state.update { it.copy(error = e.userMessage) }
            Result.failure(e)
        } finally {
            _state.update { it.copy(running = false, downloading = null, downloaded = onPhone()) }
        }
    }

    /** Downloads an older listed release on demand. */
    suspend fun download(baseUrl: String, entry: M5ChannelBundle): Result<Unit> = mutex.withLock {
        _state.update { it.copy(error = null) }
        try {
            fetch(baseUrl, entry)
            Result.success(Unit)
        } catch (e: FlasherException) {
            _state.update { it.copy(error = e.userMessage) }
            Result.failure(e)
        } finally {
            _state.update { it.copy(downloading = null, downloaded = onPhone()) }
        }
    }

    /** Opens a release on the phone: signature and contents are checked again. */
    suspend fun open(id: String): M5Bundle = withContext(Dispatchers.IO) {
        val data = zip(id).takeIf { fs.isFile(it) }?.let(fs::readBytes)
            ?: throw FlasherException(
                tr(
                    "Firmware $id is not on the phone. Connect to the internet and download it.",
                    "Firmware $id ist nicht auf dem Handy. Verbinde dich mit dem Internet und lade sie herunter.",
                ),
            )
        verifier.verify(data, fs.readText(sig(id)), "M5 release $id")
        M5Bundles.open(data).also {
            if (it.manifest.bundleId != id) throw SignatureException("zip $id contains ${it.manifest.bundleId}")
        }
    }

    private suspend fun fetch(baseUrl: String, entry: M5ChannelBundle) = withContext(Dispatchers.IO) {
        _state.update { it.copy(downloading = entry.id, progress = 0f) }
        val part = dir / (safe(entry.id) + ".zip.part")
        try {
            release.download(resolveUrl(baseUrl, entry.url), fs, part, limit = entry.size) { done ->
                _state.update { it.copy(progress = done.toFloat() / entry.size.coerceAtLeast(1)) }
            }
            val data = fs.readBytes(part)
            if (data.size.toLong() != entry.size) throw SignatureException("M5 release ${entry.id}: size ${data.size}, expected ${entry.size}")
            if (!sha256Hex(data).equals(entry.sha256, ignoreCase = true)) throw SignatureException("M5 release ${entry.id}: SHA-256 mismatch")
            val sigBytes = release.get(baseUrl, entry.sigUrl) ?: throw SignatureException("M5 release ${entry.id}: no signature on the server")
            val sigText = sigBytes.decodeToString()
            verifier.verify(data, sigText, "M5 release ${entry.id}")
            M5Bundles.open(data) // contents match the manifest
            fs.writeText(sig(entry.id), sigText)
            fs.delete(zip(entry.id), mustExist = false)
            fs.atomicMove(part, zip(entry.id))
        } finally {
            fs.delete(part, mustExist = false)
        }
    }

    /** Keeps the channel's latest and the two newest others that are still listed. */
    private fun prune(channel: M5Channel) {
        val listed = channel.bundles.map { it.id }
        val keep = (listOfNotNull(channel.latest) + listed.filter { it != channel.latest && isDownloaded(it) }.take(2)).toSet()
        for (id in onPhone()) {
            if (id !in keep) {
                fs.delete(zip(id), mustExist = false)
                fs.delete(sig(id), mustExist = false)
            }
        }
    }
}
