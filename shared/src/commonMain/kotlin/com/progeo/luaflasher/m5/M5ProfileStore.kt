package com.progeo.luaflasher.m5

import com.progeo.core.security.SecretCipher
import com.progeo.luaflasher.core.bundle.BundleFormat
import com.progeo.luaflasher.core.m5.M5Config
import com.progeo.luaflasher.data.AssignedMerge
import com.progeo.luaflasher.data.AssignedRef
import com.progeo.luaflasher.data.LocalEntry
import com.progeo.luaflasher.data.MergeStep
import com.progeo.luaflasher.data.MergeSummary
import com.progeo.luaflasher.data.RemoteEntry
import com.progeo.luaflasher.data.StoreGuard
import com.progeo.luaflasher.platform.isFile
import com.progeo.luaflasher.platform.nowIso
import com.progeo.luaflasher.platform.randomUuid
import com.progeo.luaflasher.platform.readText
import com.progeo.luaflasher.platform.writeAtomically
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

/** Where an M5 profile came from. */
enum class M5Source { QR, DEVICE, SERVER }

/**
 * The config.py of one M5, named after its device hash. Comes from the backend's M5 config QR code
 * (device provisioning) or is read from an M5 over USB.
 */
data class M5Profile(
    val id: String,
    val name: String,
    val config: M5Config,
    val source: M5Source,
    /** ISO time of the scan or the read. */
    val savedAt: String,
    /** Set while this is the unchanged copy of a profile assigned on the server ([AssignedSync]). */
    val assigned: AssignedRef? = null,
) {
    val deviceHash: String? get() = config.deviceHash

    /** Compared by the rendered config.py - M5Config has no value equality. */
    fun entry() = LocalEntry(id, name, config.render(), assigned)
}

/**
 * M5 profiles on disk, next to the LUA profiles but separate (another file format). Each config is
 * encrypted with an Android Keystore key: it contains the device token.
 */
class M5ProfileStore(private val fs: FileSystem, private val file: Path, private val cipher: SecretCipher) {

    @Serializable
    private data class Stored(
        val id: String,
        val name: String,
        val config: String,
        val source: String,
        val savedAt: String,
        val assigned: AssignedRef? = null,
    )

    @Serializable
    private data class StoredFile(val format: Int = 1, val profiles: List<Stored>)

    private val mutex = Mutex()
    private val guard = StoreGuard(fs, file)
    private val _profiles = MutableStateFlow<List<M5Profile>>(emptyList())
    val profiles: StateFlow<List<M5Profile>> = _profiles.asStateFlow()

    /** Why the file could not be read; while set, nothing is saved (see [StoreGuard]). */
    val loadError: StateFlow<String?> = guard.error

    /** Profiles that no longer parse: not shown, but written back unchanged instead of being lost. */
    private var unreadable: List<Stored> = emptyList()

    fun get(id: String?): M5Profile? = _profiles.value.firstOrNull { it.id == id }

    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { loadLocked() } }

    private fun loadLocked() {
        try {
            val stored = if (fs.isFile(file)) BundleFormat.json.decodeFromString<StoredFile>(fs.readText(file)).profiles else emptyList()
            val readable = ArrayList<M5Profile>()
            val broken = ArrayList<Stored>()
            for (p in stored) {
                // A profile that no longer parses does not block the others.
                runCatching { M5Profile(p.id, p.name, M5Config.parse(cipher.decrypt(p.config)), M5Source.valueOf(p.source), p.savedAt, p.assigned) }
                    .onSuccess { readable += it }
                    .onFailure { broken += p }
            }
            _profiles.value = readable.sortedBy { it.name.lowercase() }
            unreadable = broken
            guard.loadedOk()
        } catch (e: Exception) {
            guard.loadFailed(e)
        }
    }

    /**
     * Stores [config] as the profile of its device hash: the phone's own profile with that name is
     * updated in place (a new QR code or a newer read replaces the old values). A server copy of
     * that name is left as it is - then this is a new profile, and the server copy shows as
     * divergent if it differs.
     */
    suspend fun saveConfig(config: M5Config, source: M5Source): M5Profile {
        val now = nowIso()
        val name = config.deviceHash ?: "M5 $now"
        val existing = _profiles.value.firstOrNull { it.name == name && it.assigned == null }
        val profile = M5Profile(existing?.id ?: randomUuid(), name, config, source, now)
        write { list -> list.filter { it.id != profile.id } + profile }
        return profile
    }

    suspend fun delete(id: String) = write { list -> list.filter { it.id != id } }

    /** The server copies that differ from a profile of the same name on the phone. */
    fun divergentIds(list: List<M5Profile> = _profiles.value): Set<String> = AssignedMerge.divergentIds(list.map { it.entry() })

    /**
     * Brings the M5 profiles assigned on the server ([remote], content: config.py) to the phone,
     * by [AssignedMerge]'s rule: nothing the phone has is overwritten. A config.py that does not
     * parse is skipped (it can't be flashed anyway).
     */
    suspend fun applyAssigned(remote: List<RemoteEntry<String>>): MergeSummary {
        // Compared as the phone renders it, so a server text with other spacing is no change.
        val parsed = remote.mapNotNull { r ->
            runCatching { M5Config.parse(r.content) }.getOrNull()?.let { config -> r.copy(content = config.render()) to config }
        }
        val configs = parsed.associate { (r, config) -> r.serverId to config }
        var summary = MergeSummary()
        val now = nowIso()
        write { list ->
            val steps = AssignedMerge.plan(list.map { it.entry() } + unreadable.map { LocalEntry(it.id, it.name, "", it.assigned) },
                parsed.map { it.first }) { randomUuid() }
            // An unreadable stored copy is never touched.
            val readableIds = list.map { it.id }.toSet()
            val applied = steps.filter { it !is MergeStep.Remove || it.localId in readableIds }
                .filter { it !is MergeStep.Update || it.localId in readableIds }
            summary = AssignedMerge.summary(applied)
            var updated = list
            for (step in applied) {
                updated = when (step) {
                    is MergeStep.Add -> updated + step.remote.toProfile(step.localId, configs.getValue(step.remote.serverId), now)
                    is MergeStep.Update -> updated.map {
                        if (it.id == step.localId) step.remote.toProfile(it.id, configs.getValue(step.remote.serverId), now) else it
                    }
                    is MergeStep.Remove -> updated.filter { it.id != step.localId }
                }
            }
            updated
        }
        return summary
    }

    private fun RemoteEntry<String>.toProfile(id: String, config: M5Config, now: String) =
        M5Profile(id, name, config, M5Source.SERVER, now, AssignedRef(serverId, version, updatedAt, updatedBy, loadedAt = now))

    /** Restore: adds the profiles whose id is not on the phone; returns how many. */
    suspend fun addMissing(incoming: List<M5Profile>): Int {
        var added = 0
        write { list ->
            val ids = list.map { it.id }.toSet() + unreadable.map { it.id }
            val new = incoming.distinctBy { it.id }.filter { it.id !in ids }
            added = new.size
            list + new
        }
        return added
    }

    private suspend fun write(change: (List<M5Profile>) -> List<M5Profile>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            guard.checkWritable(::loadLocked)
            val updated = change(_profiles.value).sortedBy { it.name.lowercase() }
            val ids = updated.map { it.id }.toSet()
            val stored = StoredFile(
                profiles = updated.map { Stored(it.id, it.name, cipher.encrypt(it.config.render()), it.source.name, it.savedAt, it.assigned) } +
                    unreadable.filter { it.id !in ids },
            )
            fs.writeAtomically(file, BundleFormat.json.encodeToString(StoredFile.serializer(), stored).encodeToByteArray())
            _profiles.value = updated
        }
    }
}
