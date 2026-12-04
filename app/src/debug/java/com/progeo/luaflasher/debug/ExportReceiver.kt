package com.progeo.luaflasher.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.progeo.luaflasher.core.config.DeviceConfigBuilder
import com.progeo.luaflasher.graph
import com.progeo.luaflasher.router.OutboxOp
import com.progeo.luaflasher.router.RouterRecord
import com.progeo.luaflasher.router.RouterStore
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds only (src/debug): writes the profiles and routers on the phone, decrypted, into
 * the app's private cache (`cache/export/`), for a rescue over adb:
 *
 *     adb shell am broadcast -n com.progeo.toolbox/com.progeo.luaflasher.debug.ExportReceiver
 *     adb exec-out run-as com.progeo.toolbox cat cache/export/<file> > <file>
 *     adb shell am broadcast -n com.progeo.toolbox/com.progeo.luaflasher.debug.ExportReceiver --ez clear true
 *
 * The files contain secrets (Wi-Fi keys, tokens, router passwords): they stay in the app's
 * private directory and only `run-as` (debug builds) can read them. Only counts are logged.
 */
class ExportReceiver : BroadcastReceiver() {
    private companion object {
        const val TAG = "ExportReceiver"
        val pretty = Json { prettyPrint = true; encodeDefaults = false }

        fun safeName(name: String) = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "unnamed" }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val dir = File(context.cacheDir, "export")
        if (intent.getBooleanExtra("clear", false)) {
            dir.deleteRecursively()
            Log.i(TAG, "export cleared")
            return
        }
        val graph = context.graph
        val pending = goAsync()
        graph.appScope.launch {
            try {
                dir.deleteRecursively()
                dir.mkdirs()
                graph.profiles.load()
                graph.routerStore.load()
                val template = runCatching { graph.currentTemplate() }.getOrNull()

                val profiles = graph.profiles.profiles.value
                val used = HashSet<String>()
                for (p in profiles) {
                    var base = "profile-${safeName(p.name)}"
                    if (!used.add(base)) base = "$base-${p.id.take(8)}".also { used.add(it) }
                    val doc = buildJsonObject {
                        put("kind", "luaflasher-profile")
                        put("format", 1)
                        put("id", p.id)
                        put("name", p.name)
                        p.boardReadAt?.let { put("board_read_at", it) }
                        put("config", p.config)
                    }
                    File(dir, "$base.json").writeText(pretty.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), doc))
                    // As it would be flashed (the newest bundle's template fills in its defaults).
                    if (template != null) {
                        runCatching { DeviceConfigBuilder.lua(template, p.config) }
                            .onSuccess { File(dir, "$base.device_config.lua").writeText(it) }
                    }
                }

                val routers = graph.routerStore.routers.value
                for (r in routers) {
                    File(dir, "router-${safeName(r.serial)}.json")
                        .writeText(RouterStore.json.encodeToString(RouterRecord.serializer(), r))
                }
                val outbox = graph.routerStore.outbox.value
                File(dir, "router-outbox.json").writeText(RouterStore.json.encodeToString(ListSerializer(OutboxOp.serializer()), outbox))

                File(dir, "index.txt").writeText(dir.listFiles().orEmpty().map { it.name }.sorted().joinToString("\n", postfix = "\n"))
                Log.i(TAG, "exported ${profiles.size} profiles, ${routers.size} routers, ${outbox.size} outbox entries")
            } catch (e: Exception) {
                Log.e(TAG, "export failed: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
