package com.progeo.luaflasher.data

import com.progeo.luaflasher.platform.nowMillis
import com.progeo.core.auth.AuthState
import com.progeo.core.auth.BackendClient
import com.progeo.core.auth.BackendException
import com.progeo.core.auth.BackendNotFoundException
import com.progeo.core.auth.BackendUnreachableException
import com.progeo.core.auth.NotLoggedInException
import com.progeo.lang.tr
import com.progeo.luaflasher.m5.M5ProfileStore
import com.progeo.luaflasher.router.RouterBackend
import com.progeo.luaflasher.router.RouterRecord
import com.progeo.luaflasher.router.RouterSync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

data class AssignedSyncState(
    val running: Boolean = false,
    /** When the last check got an answer (ms). */
    val lastSuccess: Long? = null,
    /** Why the last check failed (null: it did not, or there was nothing to check: not logged in). */
    val error: String? = null,
    /** What is assigned to this user (last answer). */
    val profiles: Int = 0,
    val routers: Int = 0,
    /** What the last check changed on the phone. */
    val changes: MergeSummary = MergeSummary(),
)

/**
 * Checks which configurations staff assigned to this user on the server (portal: /staff/flasher/)
 * and loads them: device profiles (LUA and M5) and routers (with credentials if assigned with them).
 *
 * Profiles follow [AssignedMerge]: a profile the phone already has is never overwritten; a server
 * profile whose name a different profile on the phone has is added next to it and shows as
 * divergent. Routers follow [RouterSync.mergeRemote]: the server's record, unless the phone has
 * unsent changes for it.
 *
 * Runs on app start, after a login and with the daily sync; offline, logged out or against a
 * backend without the endpoint it does nothing.
 */
class AssignedSync(
    private val backend: BackendClient,
    private val profiles: ProfileStore,
    private val m5Profiles: M5ProfileStore,
    private val routers: RouterSync,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(AssignedSyncState())
    val state: StateFlow<AssignedSyncState> = _state.asStateFlow()

    /** Fails only for an answer that is an error (network gone and logged out are no failure). */
    suspend fun check(): Result<MergeSummary> = mutex.withLock {
        if (backend.state.value !is AuthState.LoggedIn) return Result.success(MergeSummary())
        _state.update { it.copy(running = true) }
        try {
            val answer = backend.get(PATH) as? JsonObject ?: throw BackendException(tr("Unexpected answer from the ProGeo server.", "Unerwartete Antwort vom ProGeo-Server."))
            val parsed = parse(answer)
            val changes = profiles.applyAssigned(parsed.lua) + m5Profiles.applyAssigned(parsed.m5)
            for (record in parsed.routers) {
                routers.mergeRemote(record)
            }
            _state.update {
                it.copy(
                    lastSuccess = nowMillis(), error = null, changes = changes,
                    profiles = parsed.lua.size + parsed.m5.size, routers = parsed.routers.size,
                )
            }
            Result.success(changes)
        } catch (e: NotLoggedInException) {
            Result.success(MergeSummary())
        } catch (e: BackendUnreachableException) {
            Result.success(MergeSummary())
        } catch (e: BackendNotFoundException) {
            // A backend without the LUA Flasher module (FLASHER_ENABLED off): nothing is assigned.
            Result.success(MergeSummary())
        } catch (e: BackendException) {
            _state.update { it.copy(error = e.userMessage) }
            Result.failure(e)
        } catch (e: StoreUnreadableException) {
            // The profiles on the phone can't be read: nothing is written (StoreGuard).
            _state.update { it.copy(error = e.message) }
            Result.failure(e)
        } finally {
            _state.update { it.copy(running = false) }
        }
    }

    data class Parsed(
        val lua: List<RemoteEntry<JsonObject>>,
        val m5: List<RemoteEntry<String>>,
        val routers: List<RouterRecord>,
    )

    companion object {
        const val PATH = "${RouterBackend.BASE}assigned/"

        /** The answer of GET assigned/; entries it can't read are skipped (the others still load). */
        fun parse(answer: JsonObject): Parsed {
            val lua = ArrayList<RemoteEntry<JsonObject>>()
            val m5 = ArrayList<RemoteEntry<String>>()
            for (item in (answer["profiles"] as? JsonArray).orEmpty()) {
                val p = item as? JsonObject ?: continue
                val id = p.str("id") ?: continue
                val name = p.str("name") ?: continue
                val version = (p["version"] as? JsonPrimitive)?.intOrNull ?: continue
                val updatedAt = p.str("updated_at")
                val updatedBy = p.str("updated_by")
                when (p.str("kind")) {
                    "lua" -> (p["config"] as? JsonObject)?.let { lua += RemoteEntry(id, name, it, version, updatedAt, updatedBy) }
                    "m5" -> p.str("config_py")?.let { m5 += RemoteEntry(id, name, it, version, updatedAt, updatedBy) }
                }
            }
            val routers = (answer["routers"] as? JsonArray).orEmpty().mapNotNull { item ->
                (item as? JsonObject)?.let { runCatching { RouterBackend.parseRecord(it) }.getOrNull() }
            }
            return Parsed(lua, m5, routers)
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
    }
}
