package com.progeo.luaflasher.data

import com.progeo.lang.tr
import com.progeo.luaflasher.core.BundleException
import com.progeo.luaflasher.core.bundle.Bundle
import com.progeo.luaflasher.core.bundle.BundleFormat
import com.progeo.luaflasher.core.bundle.BundleValidator
import com.progeo.luaflasher.core.io.sha256Hex
import com.progeo.luaflasher.platform.children
import com.progeo.luaflasher.platform.deleteAll
import com.progeo.luaflasher.platform.isDirectory
import com.progeo.luaflasher.platform.isFile
import com.progeo.luaflasher.platform.nowMillis
import com.progeo.luaflasher.platform.readBytes
import com.progeo.luaflasher.platform.readText
import com.progeo.luaflasher.platform.writeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

/** A complete, verified bundle on the phone. */
@Serializable
data class StoredBundle(
    val id: String,
    val release: String,
    val firmware: String,
    val configSchema: Int,
    val sha256: String,
    val size: Long,
    /** Signature checked against the app's keys; false = developer import. */
    val signed: Boolean,
    val keyId: String? = null,
    val created: String? = null,
    val notes: String? = null,
    val storedAt: Long,
    val pinned: Boolean = false,
    val lfsModules: List<String> = emptyList(),
)

/**
 * `filesDir/bundles/<id>/` with `bundle.zip` and `meta.json` (PLAN.md section 4, step 1).
 * Bundles arrive through [add] only after their signature (or developer import) was checked.
 */
class BundleStore(private val fs: FileSystem, private val root: Path) {
    private val mutex = Mutex()
    private val _bundles = MutableStateFlow<List<StoredBundle>>(emptyList())
    val bundles: StateFlow<List<StoredBundle>> = _bundles.asStateFlow()

    init {
        fs.createDirectories(root)
        _bundles.value = scan()
    }

    private fun scan(): List<StoredBundle> = fs.children(root)
        .filter { fs.isDirectory(it) }
        .filter { dir ->
            // Left over from an import that was interrupted before the atomic rename.
            if (dir.name.startsWith(".tmp-")) fs.deleteAll(dir)
            !dir.name.startsWith(".tmp-")
        }
        .mapNotNull { dir ->
            val meta = dir / META
            val zip = dir / ZIP
            if (!fs.isFile(meta) || !fs.isFile(zip)) {
                fs.deleteAll(dir) // half-finished import
                return@mapNotNull null
            }
            runCatching { BundleFormat.json.decodeFromString<StoredBundle>(fs.readText(meta)) }.getOrNull()
        }
        .sortedByDescending { it.created ?: "" }

    fun get(id: String): StoredBundle? = _bundles.value.firstOrNull { it.id == id }

    /**
     * Validates [zip] (contents against bundle.json) and moves it into the store atomically.
     * The caller has already checked size, hash and signature of a download.
     */
    suspend fun add(zip: Path, signed: Boolean, keyId: String?, notes: String?, expectedId: String? = null): StoredBundle =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val bytes = fs.readBytes(zip)
                val bundle = BundleValidator.validate(bytes)
                val manifest = bundle.manifest
                val damaged = tr("The bundle is damaged.", "Das Bundle ist beschädigt.")
                if (expectedId != null && manifest.bundleId != expectedId) {
                    throw BundleException(damaged, "bundle.json says ${manifest.bundleId}, channel says $expectedId")
                }
                if (!SAFE_ID.matches(manifest.bundleId)) throw BundleException(damaged, "bad bundle id ${manifest.bundleId}")
                val existing = get(manifest.bundleId)
                val stored = StoredBundle(
                    id = manifest.bundleId,
                    release = manifest.release,
                    firmware = manifest.firmware.version,
                    configSchema = manifest.configSchema,
                    sha256 = sha256Hex(bytes),
                    size = bytes.size.toLong(),
                    signed = signed,
                    keyId = keyId,
                    created = manifest.created,
                    notes = notes?.takeIf { it.isNotBlank() },
                    storedAt = nowMillis(),
                    pinned = existing?.pinned ?: false,
                    lfsModules = manifest.lfs.modules,
                )
                val tmp = root / ".tmp-${manifest.bundleId}"
                fs.deleteAll(tmp)
                fs.createDirectories(tmp)
                fs.copy(zip, tmp / ZIP)
                fs.writeText(tmp / META, BundleFormat.json.encodeToString(StoredBundle.serializer(), stored))
                val dir = root / manifest.bundleId
                fs.deleteAll(dir)
                try {
                    fs.atomicMove(tmp, dir)
                } catch (e: okio.IOException) {
                    throw BundleException(tr("The bundle could not be saved.", "Das Bundle konnte nicht gespeichert werden."), "rename failed: ${e.message}")
                }
                _bundles.value = scan()
                stored
            }
        }

    /** Loads a stored bundle for flashing: re-checks the zip's SHA-256, then its contents. */
    suspend fun load(id: String): Bundle = withContext(Dispatchers.IO) {
        val meta = get(id)
            ?: throw BundleException(tr("The bundle is no longer on the phone.", "Das Bundle ist nicht mehr auf dem Handy."), id)
        val bytes = fs.readBytes(root / id / ZIP)
        if (sha256Hex(bytes) != meta.sha256) {
            throw BundleException(
                tr(
                    "The stored bundle is damaged. Delete it and download it again.",
                    "Das gespeicherte Bundle ist beschädigt. Lösch es und lade es erneut herunter.",
                ),
                "SHA-256 of $id changed",
            )
        }
        BundleValidator.validate(bytes)
    }

    suspend fun setPinned(id: String, pinned: Boolean) = update(id) { it.copy(pinned = pinned) }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            fs.deleteAll(root / id)
            _bundles.value = scan()
        }
    }

    /** Keeps [latestId], pinned bundles and the [keepOthers] most recent others (PLAN.md section 4). */
    suspend fun prune(latestId: String?, keepOthers: Int = 2) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val others = _bundles.value.filter { it.id != latestId && !it.pinned }.sortedByDescending { it.created ?: "" }
            others.drop(keepOthers).forEach { fs.deleteAll(root / it.id) }
            _bundles.value = scan()
        }
    }

    private suspend fun update(id: String, change: (StoredBundle) -> StoredBundle) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val meta = get(id) ?: return@withLock
            fs.writeText(root / id / META, BundleFormat.json.encodeToString(StoredBundle.serializer(), change(meta)))
            _bundles.value = scan()
        }
    }

    companion object {
        private const val ZIP = "bundle.zip"
        private const val META = "meta.json"
        private val SAFE_ID = Regex("[A-Za-z0-9._-]{1,100}")
    }
}
