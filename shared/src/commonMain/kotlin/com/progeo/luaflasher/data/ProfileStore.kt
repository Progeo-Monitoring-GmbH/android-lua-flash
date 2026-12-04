package com.progeo.luaflasher.data

import com.progeo.core.security.SecretCipher
import com.progeo.lang.tr
import com.progeo.luaflasher.core.bundle.BundleFormat
import com.progeo.luaflasher.core.config.DeviceConfigBuilder
import com.progeo.luaflasher.core.config.FieldKind
import com.progeo.luaflasher.core.config.LuaJson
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.FileSystem
import okio.Path

/**
 * A device configuration: the content of `device_config.lua` as JSON, so every value can be
 * edited. Profiles come from a config QR code or are read from a board over USB, and are named
 * after their `device.device_hash`. When flashing, the bundle's template supplies defaults for
 * anything the profile does not set.
 */
@Serializable
data class Profile(
    val id: String = randomUuid(),
    val name: String,
    val config: JsonObject = JsonObject(emptyMap()),
    /** When the config was read from a board over USB (ISO time), if it was. */
    val boardReadAt: String? = null,
    /** Set while this is the unchanged copy of a profile assigned on the server ([AssignedSync]). */
    val assigned: AssignedRef? = null,
) {
    val deviceHash: String?
        get() = (LuaJson.get(config, DeviceConfigBuilder.DEVICE_HASH) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

    fun entry() = LocalEntry(id, name, config, assigned)

    /** The name in pickers: a server copy says so (two profiles may share a name). */
    fun pickerLabel(divergent: Boolean): String = when {
        assigned == null -> name
        divergent -> "$name (" + tr("assigned v${assigned.version} · divergent", "zugewiesen v${assigned.version} · abweichend") + ")"
        else -> "$name (" + tr("assigned v${assigned.version}", "zugewiesen v${assigned.version}") + ")"
    }
}

/**
 * Profiles on disk. The config of each profile is encrypted as a whole with an Android
 * Keystore key: a config contains the Wi-Fi password and the server token.
 * Fields older versions stored (e.g. the server `source` of fetched profiles) are ignored on load.
 */
class ProfileStore(
    private val fs: FileSystem,
    private val file: Path,
    private val cipher: SecretCipher,
    /** Field types from the template, to migrate format-1 profiles. */
    private val kindOf: (String) -> FieldKind? = { null },
) {

    @Serializable
    private data class StoredProfile(
        val id: String,
        val name: String,
        /** base64(iv + AES-GCM(config JSON)) */
        val config: String? = null,
        val boardReadAt: String? = null,
        val assigned: AssignedRef? = null,
        // format 1: dotted paths, secrets separately
        val values: Map<String, String> = emptyMap(),
        val secrets: Map<String, String> = emptyMap(),
    )

    @Serializable
    private data class StoredFile(val format: Int = 2, val profiles: List<StoredProfile>)

    private val mutex = Mutex()
    private val guard = StoreGuard(fs, file)
    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    /** Why the profiles could not be read; while set, nothing is saved (see [StoreGuard]). */
    val loadError: StateFlow<String?> = guard.error

    fun get(id: String?): Profile? = _profiles.value.firstOrNull { it.id == id }

    suspend fun load() = withContext(Dispatchers.IO) { mutex.withLock { loadLocked() } }

    private fun loadLocked() {
        try {
            _profiles.value = if (fs.isFile(file)) {
                val stored = BundleFormat.json.decodeFromString<StoredFile>(fs.readText(file))
                stored.profiles.map { p ->
                    val config = p.config?.let { BundleFormat.json.decodeFromString<JsonObject>(cipher.decrypt(it)) }
                        ?: fromDotted(p.values + p.secrets.mapValues { (_, v) -> cipher.decrypt(v) }, kindOf)
                    Profile(p.id, p.name, config, p.boardReadAt, p.assigned)
                }.sortedBy { it.name.lowercase() }
            } else {
                emptyList()
            }
            guard.loadedOk()
        } catch (e: Exception) {
            guard.loadFailed(e)
        }
    }

    /**
     * Saves [profile]. A server copy ([Profile.assigned]) stays one only while name and config are
     * the server's: changed on the phone, it becomes the phone's own profile, which a later check
     * of the assignments never overwrites ([AssignedMerge]).
     */
    suspend fun save(profile: Profile) = write { list ->
        val old = list.firstOrNull { it.id == profile.id }
        val kept = when {
            old?.assigned == null -> profile.copy(assigned = null)
            old.name == profile.name && old.config == profile.config -> profile.copy(assigned = old.assigned)
            else -> profile.copy(assigned = null)
        }
        list.filter { it.id != profile.id } + kept
    }

    suspend fun delete(id: String) = write { list -> list.filter { it.id != id } }

    /** The server copies that differ from a profile of the same name on the phone. */
    fun divergentIds(list: List<Profile> = _profiles.value): Set<String> = AssignedMerge.divergentIds(list.map { it.entry() })

    /**
     * Brings the profiles assigned on the server ([remote]) to the phone, by [AssignedMerge]'s
     * rule: nothing the phone has is overwritten. Planned and written under the store's lock.
     */
    suspend fun applyAssigned(remote: List<RemoteEntry<JsonObject>>): MergeSummary {
        var summary = MergeSummary()
        val now = nowIso()
        write { list ->
            val steps = AssignedMerge.plan(list.map { it.entry() }, remote) { randomUuid() }
            summary = AssignedMerge.summary(steps)
            var updated = list
            for (step in steps) {
                updated = when (step) {
                    is MergeStep.Add -> updated + step.remote.toProfile(step.localId, now)
                    is MergeStep.Update -> updated.map { if (it.id == step.localId) step.remote.toProfile(it.id, now, it.boardReadAt) else it }
                    is MergeStep.Remove -> updated.filter { it.id != step.localId }
                }
            }
            updated
        }
        return summary
    }

    private fun RemoteEntry<JsonObject>.toProfile(id: String, now: String, boardReadAt: String? = null) = Profile(
        id = id,
        name = name,
        config = content,
        boardReadAt = boardReadAt,
        assigned = AssignedRef(serverId, version, updatedAt, updatedBy, loadedAt = now),
    )

    /** Restore: adds the profiles whose id is not on the phone; returns how many. */
    suspend fun addMissing(incoming: List<Profile>): Int {
        var added = 0
        write { list ->
            val ids = list.map { it.id }.toSet()
            val new = incoming.distinctBy { it.id }.filter { it.id !in ids }
            added = new.size
            list + new
        }
        return added
    }

    /**
     * Stores a config read from a board over USB, named after its device hash. The phone's own
     * profile with that name is updated in place; a server copy of that name is left as it is
     * (then the read profile is new, and the server copy shows as divergent if it differs).
     */
    suspend fun saveFromBoard(config: JsonObject): Profile {
        val hash = (LuaJson.get(config, DeviceConfigBuilder.DEVICE_HASH) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        val now = nowIso()
        val name = hash ?: "board $now"
        val existing = _profiles.value.firstOrNull { it.name == name && it.assigned == null }
        val profile = Profile(id = existing?.id ?: randomUuid(), name = name, config = config, boardReadAt = now)
        save(profile)
        return profile
    }

    private suspend fun write(change: (List<Profile>) -> List<Profile>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            guard.checkWritable(::loadLocked)
            val updated = change(_profiles.value).sortedBy { it.name.lowercase() }
            val stored = StoredFile(
                profiles = updated.map { p ->
                    StoredProfile(
                        id = p.id,
                        name = p.name,
                        config = cipher.encrypt(BundleFormat.json.encodeToString(JsonObject.serializer(), p.config)),
                        boardReadAt = p.boardReadAt,
                        assigned = p.assigned,
                    )
                },
            )
            fs.writeAtomically(file, BundleFormat.json.encodeToString(StoredFile.serializer(), stored).encodeToByteArray())
            _profiles.value = updated
        }
    }

    companion object {
        const val DEVICE_HASH = DeviceConfigBuilder.DEVICE_HASH

        /** Format-1 profiles kept dotted paths as text; [kindOf] (the template) gives each value its type. */
        fun fromDotted(values: Map<String, String>, kindOf: (String) -> FieldKind?): JsonObject {
            var config = JsonObject(emptyMap())
            for ((path, text) in values) {
                if (text.isEmpty()) continue
                val value = LuaJson.typed(text, kindOf(path) ?: FieldKind.STRING) ?: JsonPrimitive(text)
                config = LuaJson.with(config, path, value)
            }
            return config
        }
    }
}
