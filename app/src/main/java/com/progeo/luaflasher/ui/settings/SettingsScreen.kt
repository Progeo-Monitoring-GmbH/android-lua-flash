package com.progeo.luaflasher.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.progeo.lang.tr
import com.progeo.luaflasher.BuildConfig
import com.progeo.core.auth.AuthState
import com.progeo.luaflasher.data.AppSettings
import com.progeo.luaflasher.data.SettingsRepository
import com.progeo.luaflasher.graph
import com.progeo.core.ui.Section
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onImpressum: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsState(AppSettings())
    val auth by graph.backend.state.collectAsState()
    var baseUrl by remember { mutableStateOf(settings.baseUrl) }
    LaunchedEffect(settings.baseUrl) { baseUrl = settings.baseUrl }
    var backendUrl by remember { mutableStateOf(settings.backendUrl) }
    LaunchedEffect(settings.backendUrl) { backendUrl = settings.backendUrl }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(tr("Settings", "Einstellungen"), style = MaterialTheme.typography.headlineMedium)

        Section(tr("Release channel", "Release-Kanal")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSettings.CHANNELS.forEach { channel ->
                    FilterChip(
                        selected = settings.channel == channel,
                        onClick = {
                            scope.launch {
                                graph.settings.setChannel(channel)
                                graph.sync.loadCached()
                                graph.sync.sync()
                            }
                        },
                        label = { Text(channel) },
                    )
                }
            }
            Text(tr("Releases are downloaded from ${settings.baseUrl}", "Releases werden von ${settings.baseUrl} geladen"), style = MaterialTheme.typography.bodySmall)
        }

        Section(tr("ProGeo account", "ProGeo-Konto")) {
            when (val a = auth) {
                // Not shown in practice: the app sits behind the login (AuthGate).
                AuthState.LoggedOut -> Text(tr("Not signed in.", "Nicht angemeldet."), style = MaterialTheme.typography.bodySmall)
                is AuthState.LoggedIn -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("Signed in as ${a.username ?: "?"}", "Angemeldet als ${a.username ?: "?"}") +
                            if (a.claims?.isDemo == true) tr(" (demo, read-only)", " (Demo, nur lesen)") else "",
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { scope.launch { graph.backend.logout() } }) { Text(tr("Log out", "Abmelden")) }
                }
            }
            Text("Server: ${settings.backendUrl}", style = MaterialTheme.typography.bodySmall)
        }

        BackupSection()

        Section(tr("Boards", "Boards")) {
            SwitchRow(
                tr("Board has auto-reset (DTR/RTS)", "Board hat Auto-Reset (DTR/RTS)"),
                tr(
                    "Our boards do not: set the jumper and press RST by hand. Turn on for boards with the classic reset circuit.",
                    "Unsere Boards haben das nicht: Jumper setzen und RST von Hand drücken. Einschalten für Boards mit der klassischen Reset-Schaltung.",
                ),
                settings.autoReset,
            ) { scope.launch { graph.settings.setAutoReset(it) } }
        }

        if (SettingsRepository.DEVELOPER_MODE_AVAILABLE) Section(tr("Developer", "Entwickler")) {
            SwitchRow(
                tr("Developer mode", "Entwicklermodus"),
                tr(
                    "Allows importing unsigned bundles and changing the server. Unsigned bundles are marked everywhere.",
                    "Erlaubt das Importieren unsignierter Bundles und das Ändern des Servers. Unsignierte Bundles werden überall markiert.",
                ),
                settings.developerMode,
            ) { scope.launch { graph.settings.setDeveloperMode(it) } }
            if (settings.developerMode) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(tr("Base URL", "Basis-URL")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(onClick = { scope.launch { graph.settings.setBaseUrl(baseUrl) } }, enabled = baseUrl.startsWith("http")) { Text(tr("Save", "Speichern")) }
                    TextButton(onClick = { scope.launch { graph.settings.setBaseUrl(AppSettings.DEFAULT_BASE_URL) } }) {
                        Text(tr("Reset to api.progeo.com", "Auf api.progeo.com zurücksetzen"))
                    }
                }
                OutlinedTextField(
                    value = backendUrl,
                    onValueChange = { backendUrl = it },
                    label = { Text(tr("Backend URL (login)", "Backend-URL (Anmeldung)")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row {
                    TextButton(
                        onClick = {
                            scope.launch {
                                // Tokens belong to one server; never send them to another.
                                graph.backend.logout()
                                graph.settings.setBackendUrl(backendUrl)
                            }
                        },
                        enabled = backendUrl.startsWith("https://") && backendUrl.trimEnd('/') != settings.backendUrl.trimEnd('/'),
                    ) { Text(tr("Save (logs out)", "Speichern (meldet ab)")) }
                    TextButton(onClick = {
                        scope.launch {
                            graph.backend.logout()
                            graph.settings.setBackendUrl(AppSettings.DEFAULT_BACKEND_URL)
                        }
                    }) { Text(tr("Reset", "Zurücksetzen")) }
                }
            }
        }

        Section(tr("About", "Über die App")) {
            Text("LUA Flasher ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            Text(tr("Signing keys", "Signaturschlüssel") + ": ${graph.publicKeys.keys.keys.joinToString()}", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onImpressum) { Text(tr("Impressum & open-source licenses", "Impressum & Open-Source-Lizenzen")) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles, not only the small switch.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.toggleable(value = checked, onValueChange = onChange, role = Role.Switch),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
