package com.progeo.luaflasher.ui.bundles

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.progeo.lang.tr
import com.progeo.luaflasher.core.FlasherException
import com.progeo.luaflasher.core.bundle.BundleFormat
import com.progeo.luaflasher.core.m5.M5Bundles
import com.progeo.luaflasher.data.AppSettings
import com.progeo.luaflasher.data.StoredBundle
import com.progeo.luaflasher.graph
import com.progeo.core.ui.MessageCard
import com.progeo.luaflasher.ui.formatBytes
import com.progeo.core.ui.theme.StatusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun BundlesScreen() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val bundles by graph.bundles.bundles.collectAsState()
    val sync by graph.sync.state.collectAsState()
    val settings by graph.settings.settings.collectAsState(AppSettings())
    val m5 by graph.m5Firmware.state.collectAsState()
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var confirmDelete by remember { mutableStateOf<StoredBundle?>(null) }

    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = try {
                val tmp = File(context.cacheDir, "import.zip")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                }
                val stored = try {
                    graph.bundles.add(tmp, signed = false, keyId = null, notes = tr("Imported in developer mode", "Im Entwicklermodus importiert"))
                } finally {
                    tmp.delete()
                }
                tr("Imported ${stored.id} (unsigned)", "${stored.id} importiert (unsigniert)") to false
            } catch (e: FlasherException) {
                (e.userMessage + "\n" + (e.message ?: "")) to true
            } catch (e: Exception) {
                tr("Import failed", "Import fehlgeschlagen") + ": ${e.message}" to true
            }
        }
    }

    val available = sync.channel?.bundles.orEmpty().filter { entry -> bundles.none { it.id == entry.id } }
    val m5Channel = m5.channel
    val m5Entries = m5Channel?.bundles.orEmpty()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Bundles", style = MaterialTheme.typography.headlineMedium) }
        message?.let { (text, isError) -> item { MessageCard(text, error = isError) } }
        sync.error?.let { item { MessageCard(it) } }

        item { Text(tr("On this phone", "Auf diesem Handy"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        if (bundles.isEmpty()) {
            item {
                Text(
                    tr(
                        "None yet. Sync on the home screen while online.",
                        "Noch keine. Synchronisiere online auf dem Startbildschirm.",
                    ),
                )
            }
        }
        items(bundles, key = { it.id }) { b ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(b.release, style = MaterialTheme.typography.titleMedium)
                            Text(tr("firmware ${b.firmware}", "Firmware ${b.firmware}"), style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { scope.launch { graph.bundles.setPinned(b.id, !b.pinned) } }) {
                            Icon(if (b.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, contentDescription = if (b.pinned) tr("Unpin", "Lösen") else tr("Pin", "Anheften"))
                        }
                        IconButton(onClick = { confirmDelete = b }) { Icon(Icons.Default.Delete, contentDescription = tr("Delete", "Löschen")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    if (b.signed) tr("signed (${b.keyId})", "signiert (${b.keyId})") else tr("UNSIGNED", "UNSIGNIERT"),
                                    color = if (b.signed) StatusColors.ok else MaterialTheme.colorScheme.error,
                                )
                            },
                        )
                        if (sync.channel?.latest == b.id) AssistChip(onClick = {}, label = { Text(tr("latest", "neueste")) })
                    }
                    Text(
                        "${formatBytes(b.size)} · " + tr("created ${b.created ?: "?"}", "erstellt ${b.created ?: "?"}"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(tr("modules", "Module") + ": ${b.lfsModules.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                    b.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }

        if (available.isNotEmpty()) {
            item { Text(tr("Available in channel ${sync.channelName}", "Verfügbar im Kanal ${sync.channelName}"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            items(available, key = { "remote-" + it.id }) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.release, style = MaterialTheme.typography.titleMedium)
                        Text(tr("firmware", "Firmware") + " ${entry.firmware} · ${formatBytes(entry.size)}", style = MaterialTheme.typography.bodySmall)
                        entry.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
                        if (entry.configSchema > BundleFormat.SUPPORTED_CONFIG_SCHEMA) {
                            Text(
                                tr(
                                    "Needs a newer version of this app (config schema ${entry.configSchema}).",
                                    "Braucht eine neuere Version dieser App (Config-Schema ${entry.configSchema}).",
                                ),
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (sync.downloading == entry.id) {
                            LinearProgressIndicator(progress = { sync.downloadProgress }, modifier = Modifier.fillMaxWidth())
                        } else {
                            OutlinedButton(
                                onClick = { scope.launch { graph.sync.downloadOnDemand(entry) } },
                                enabled = sync.downloading == null && !sync.running,
                            ) { Text(tr("Download", "Herunterladen")) }
                        }
                    }
                }
            }
        }

        item { Text(tr("M5Stack (channel ${M5Bundles.CHANNEL})", "M5Stack (Kanal ${M5Bundles.CHANNEL})"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
        when {
            m5.appTooOld -> item {
                MessageCard(
                    tr(
                        "The M5 releases need a newer version of this app. Update the app.",
                        "Die M5-Releases brauchen eine neuere Version dieser App. Aktualisiere die App.",
                    ),
                )
            }
            m5.notPublished -> item { Text(tr("No M5 firmware is released yet.", "Noch keine M5-Firmware veröffentlicht.")) }
            m5Channel == null && m5.downloaded.isEmpty() -> item {
                Text(
                    tr(
                        "No release list yet. Connect to the internet and check for releases.",
                        "Noch keine Release-Liste. Verbinde dich mit dem Internet und suche nach Releases.",
                    ),
                )
            }
        }
        items(m5Entries, key = { "m5-" + it.id }) { entry ->
            val here = entry.id in m5.downloaded
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("FW ${entry.firmware}", style = MaterialTheme.typography.titleMedium)
                    Text(entry.release, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    if (here) tr("on the phone", "auf dem Handy") else tr("not downloaded", "nicht heruntergeladen"),
                                    color = if (here) StatusColors.ok else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                        if (m5Channel?.latest == entry.id) AssistChip(onClick = {}, label = { Text(tr("latest", "neueste")) })
                    }
                    Text(
                        "${formatBytes(entry.size)} · " + tr("created ${entry.created ?: "?"}", "erstellt ${entry.created ?: "?"}"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    entry.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (m5.downloading == entry.id) {
                        LinearProgressIndicator(progress = { m5.progress }, modifier = Modifier.fillMaxWidth())
                    } else if (!here && !m5.appTooOld) {
                        OutlinedButton(
                            onClick = { scope.launch { graph.m5Firmware.download(graph.settings.current().baseUrl, entry) } },
                            enabled = m5.downloading == null && !m5.running,
                        ) { Text(tr("Download", "Herunterladen")) }
                    }
                }
            }
        }
        // Releases on the phone that the cached channel does not list (no channel cached).
        val m5Unlisted = m5.downloaded.filter { id -> m5Entries.none { it.id == id } }.sorted()
        items(m5Unlisted, key = { "m5-local-" + it }) { id ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(id, style = MaterialTheme.typography.titleMedium)
                    Text(tr("on the phone", "auf dem Handy"), style = MaterialTheme.typography.bodySmall, color = StatusColors.ok)
                }
            }
        }
        m5.error?.let { item { MessageCard(it) } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(
                        "To install, open an M5 profile in the Profiles tab and connect the M5 over USB.",
                        "Zum Installieren öffne ein M5-Profil im Tab Profile und schließe den M5 per USB an.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { scope.launch { graph.syncM5() } }, enabled = !m5.running && m5.downloading == null) {
                    Text(if (m5.running) tr("Checking…", "Wird geprüft…") else tr("Check for releases", "Nach Releases suchen"))
                }
            }
        }

        if (settings.developerMode) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Developer", "Entwickler"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        tr(
                            "Import an unsigned bundle built with scripts/build_flash_bundle.ps1. It is marked unsigned everywhere.",
                            "Importiere ein unsigniertes Bundle, gebaut mit scripts/build_flash_bundle.ps1. Es wird überall als unsigniert markiert.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row {
                        OutlinedButton(onClick = { import.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
                            Text(tr("Import bundle…", "Bundle importieren…"))
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                }
            }
        }
    }

    confirmDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(tr("Delete ${b.release}?", "${b.release} löschen?")) },
            text = { Text(tr("The bundle can be downloaded again while online.", "Das Bundle kann online erneut heruntergeladen werden.")) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { graph.bundles.delete(b.id) }
                    confirmDelete = null
                }) { Text(tr("Delete", "Löschen")) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(tr("Cancel", "Abbrechen")) } },
        )
    }
}
