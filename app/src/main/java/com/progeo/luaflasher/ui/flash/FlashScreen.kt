package com.progeo.luaflasher.ui.flash

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.progeo.core.qr.CodeFormat
import com.progeo.lang.tr
import com.progeo.core.qr.CodeScanDialog
import com.progeo.luaflasher.core.FlasherException
import com.progeo.luaflasher.core.config.DeviceConfigBuilder
import com.progeo.luaflasher.core.config.Severity
import com.progeo.luaflasher.core.nodemcu.InstallMode
import com.progeo.luaflasher.core.nodemcu.InstallStep
import com.progeo.luaflasher.data.AppSettings
import com.progeo.luaflasher.flash.FlashState
import com.progeo.luaflasher.graph
import com.progeo.luaflasher.router.RouterWifi
import com.progeo.core.ui.MessageCard
import com.progeo.core.ui.Section
import com.progeo.luaflasher.ui.config.ConfigSectionCards
import com.progeo.luaflasher.ui.shareText
import com.progeo.core.ui.theme.StatusColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashScreen(profileId: String? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val state by graph.flash.state.collectAsState()
    val setup: FlashSetupViewModel = viewModel()
    val profiles by graph.profiles.profiles.collectAsState()
    LaunchedEffect(profileId, profiles) { setup.applyInitialProfile(profiles.firstOrNull { it.id == profileId }) }

    // Keep the screen on while a job is open (PLAN.md section 4).
    val activity = context as? Activity
    DisposableEffect(state != FlashState.Idle) {
        if (state != FlashState.Idle) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    BackHandler(enabled = state.isWorking) { /* never leave a running write by accident */ }

    // Leaving the screen ends the job and releases the USB adapter, so the monitor and
    // "Read from controller" can use it. Not while a write runs (leaving is blocked then),
    // and not when the activity is only recreated (rotation).
    DisposableEffect(Unit) {
        onDispose {
            val session = graph.flash
            if (activity?.isChangingConfigurations != true && !session.state.value.isWorking) session.cancel()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(if (state == FlashState.Idle) tr("Flash a board", "Board flashen") else tr("Flashing", "Flashen")) },
            navigationIcon = {
                IconButton(onClick = onClose, enabled = !state.isWorking) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back", "Zurück"))
                }
            },
        )
        if (state == FlashState.Idle) {
            SetupContent(setup)
        } else {
            WizardContent(state, setup, onClose)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupContent(vm: FlashSetupViewModel) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val bundles by graph.bundles.bundles.collectAsState()
    val profiles by graph.profiles.profiles.collectAsState()
    // Two profiles may share a name (yours and a divergent one assigned on the server).
    val divergent = remember(profiles) { graph.profiles.divergentIds(profiles) }
    val settings by graph.settings.settings.collectAsState(AppSettings())
    val devices by graph.usb.devices.collectAsState()
    val routers by graph.routerStore.routers.collectAsState()
    val routerWifis = remember(routers) { RouterWifi.of(routers) }
    var scanning by remember { mutableStateOf(false) }

    // Only complete, verified bundles; unsigned only in developer mode.
    val usable = bundles.filter { it.signed || settings.developerMode }
    LaunchedEffect(usable) {
        if (vm.bundleId == null || usable.none { it.id == vm.bundleId }) vm.bundleId = usable.maxByOrNull { it.created ?: "" }?.id
    }
    LaunchedEffect(profiles) {
        if (vm.profileId != null && profiles.none { it.id == vm.profileId }) vm.selectProfile(null)
    }
    LaunchedEffect(vm.bundleId) { vm.loadTemplate(graph) }

    val issues = vm.issues(graph)
    val errors = issues.filter { it.severity == Severity.ERROR }
    val selectedBundle = usable.firstOrNull { it.id == vm.bundleId }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (usable.isEmpty()) {
            MessageCard(
                tr(
                    "No verified bundle on the phone. Sync while online first.",
                    "Kein geprüftes Bundle auf dem Handy. Synchronisiere zuerst online.",
                ),
            )
            return@Column
        }

        Section("Bundle") {
            Dropdown(
                label = "Release",
                options = usable.map { it.id to "${it.release} · fw ${it.firmware}${if (it.signed) "" else " · " + tr("UNSIGNED", "UNSIGNIERT")}" },
                selected = vm.bundleId,
                onSelect = { vm.bundleId = it },
            )
            if (selectedBundle?.signed == false) Text(tr("Unsigned developer bundle", "Unsigniertes Entwickler-Bundle"), color = MaterialTheme.colorScheme.error)
        }

        Section(tr("Device", "Gerät")) {
            Dropdown(
                label = tr("Profile", "Profil"),
                options = listOf<Pair<String?, String>>(
                    null to tr("(no profile: template defaults only)", "(kein Profil: nur Vorgaben der Vorlage)"),
                ) +
                    profiles.map { it.id to it.pickerLabel(it.id in divergent) },
                selected = vm.profileId,
                onSelect = { id -> vm.selectProfile(profiles.firstOrNull { it.id == id }) },
            )
            OutlinedTextField(
                value = vm.deviceHash,
                onValueChange = { vm.deviceHash = it.trim() },
                label = { Text(tr("Device hash", "Device-Hash")) },
                supportingText = {
                    Text(
                        if (vm.profileId != null) {
                            tr(
                                "Taken from the profile; change it to flash the config onto another board.",
                                "Aus dem Profil übernommen; ändere ihn, um die Konfiguration auf ein anderes Board zu flashen.",
                            )
                        } else {
                            tr(
                                "From the label on the board; scan its QR code or type it.",
                                "Vom Etikett auf dem Board; scanne seinen QR-Code oder tippe ihn ein.",
                            )
                        },
                    )
                },
                singleLine = true,
                isError = vm.deviceHash.isBlank(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                trailingIcon = {
                    IconButton(onClick = { scanning = true }) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = tr("Scan the label", "Etikett scannen"))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (scanning) {
                // progeo-core's scanner (CameraX + ZXing), no Google Play services needed.
                CodeScanDialog(
                    onDismiss = { scanning = false },
                    onCode = {
                        vm.deviceHash = extractHash(it)
                        scanning = false
                    },
                    title = tr("Scan the label", "Etikett scannen"),
                    hint = tr(
                        "Hold the QR code or barcode on the board inside the frame.",
                        "Halte den QR-Code oder Barcode auf dem Board in den Rahmen.",
                    ),
                    formats = CodeFormat.LABELS,
                )
            }
        }

        Section(tr("Mode", "Modus")) {
            ModeOption(
                InstallMode.FULL,
                vm,
                tr("Full install", "Vollinstallation"),
                tr(
                    "Firmware + files, filesystem formatted. Needs the boot jumper.",
                    "Firmware + Dateien, Dateisystem formatiert. Braucht den Boot-Jumper.",
                ),
            )
            ModeOption(
                InstallMode.UPDATE,
                vm,
                tr("Update", "Update"),
                tr(
                    "Files only, if the board already runs firmware ${selectedBundle?.firmware ?: ""}.",
                    "Nur Dateien, wenn auf dem Board schon Firmware ${selectedBundle?.firmware ?: ""} läuft.",
                ),
            )
            ModeOption(
                InstallMode.CONFIG_ONLY,
                vm,
                tr("Config only", "Nur Konfiguration"),
                tr(
                    "Only config/device_config.lua, e.g. a new device hash or token.",
                    "Nur config/device_config.lua, z. B. ein neuer Device-Hash oder Token.",
                ),
            )
            CheckRow(
                vm.keepWifi,
                { vm.keepWifi = it },
                tr("Keep Wi-Fi credentials from the setup portal", "WLAN-Zugangsdaten aus dem Einrichtungsportal behalten"),
            )
            if (vm.mode == InstallMode.UPDATE) {
                CheckRow(
                    vm.ignoreFirmwareMismatch,
                    { vm.ignoreFirmwareMismatch = it },
                    tr("Expert: update even if fw.version differs", "Experte: auch aktualisieren, wenn fw.version abweicht"),
                )
            }
        }

        Section(tr("Device config", "Gerätekonfiguration")) {
            val template = vm.template
            val config = vm.config(graph)
            if (template == null || config == null) {
                Text(tr("Loading the bundle's config template…", "Konfigurationsvorlage des Bundles wird geladen…"), style = MaterialTheme.typography.bodySmall)
            } else {
                // Changes apply to this flash only; the stored profile stays as it is.
                ConfigSectionCards(
                    template = template,
                    config = config,
                    issues = issues,
                    onSetSection = vm::setSection,
                    hiddenPaths = setOf(DeviceConfigBuilder.DEVICE_HASH),
                    hiddenNote = tr("The device hash is set above.", "Der Device-Hash wird oben gesetzt."),
                    routerWifis = routerWifis,
                )
            }
        }

        Text(
            devices.firstOrNull()?.let { "Adapter: ${it.label}" } ?: tr(
                "No USB serial adapter found. Use an OTG adapter and a data cable.",
                "Kein USB-Seriell-Adapter gefunden. Verwende einen OTG-Adapter und ein Datenkabel.",
            ),
            color = if (devices.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        vm.error?.let { MessageCard(it) }

        Button(
            onClick = {
                vm.error = null
                vm.starting = true
                scope.launch {
                    try {
                        graph.flash.start(vm.job(graph), graph.usb.firstDevice())
                    } catch (e: FlasherException) {
                        vm.error = e.userMessage
                    } catch (e: Exception) {
                        vm.error = e.message ?: e.javaClass.simpleName
                    } finally {
                        vm.starting = false
                    }
                }
            },
            enabled = !vm.starting && vm.bundleId != null && vm.template != null &&
                errors.isEmpty() && vm.deviceHash.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(tr("Start", "Starten")) }
    }
}

/** Labels often carry a URL or "key=value"; take the last path or value part. */
private fun extractHash(raw: String): String {
    val trimmed = raw.trim()
    Regex("(?:device_hash|hash)=([A-Za-z0-9_-]+)").find(trimmed)?.let { return it.groupValues[1] }
    return if (trimmed.contains('/')) trimmed.trimEnd('/').substringAfterLast('/') else trimmed
}

@Composable
private fun ModeOption(mode: InstallMode, vm: FlashSetupViewModel, title: String, detail: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = vm.mode == mode, onClick = { vm.mode = mode }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = vm.mode == mode, onClick = { vm.mode = mode })
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Dropdown(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second.orEmpty(),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    onSelect(value)
                    expanded = false
                })
            }
        }
    }
}

@Composable
private fun WizardContent(state: FlashState, setup: FlashSetupViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val log by graph.flash.log.collectAsState()
    val session = graph.flash

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (state) {
            FlashState.AwaitBootMode -> {
                StepHeader(tr("Step 1 · Bootloader mode", "Schritt 1 · Bootloader-Modus"))
                BoardIllustration(jumperSet = true)
                Text(
                    tr(
                        "1. Set the boot jumper (GPIO0 to GND).\n2. Press RST.\n3. Tap Continue right away.",
                        "1. Boot-Jumper setzen (GPIO0 auf GND).\n2. RST drücken.\n3. Sofort auf Weiter tippen.",
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    tr(
                        "The board needs its own power supply; the phone does not power it.",
                        "Das Board braucht eine eigene Stromversorgung; das Handy versorgt es nicht.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { session.proceed() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Continue", "Weiter")) }
                OutlinedButton(onClick = { session.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel", "Abbrechen")) }
            }
            FlashState.Syncing -> {
                StepHeader(tr("Step 1 · Connecting", "Schritt 1 · Verbinden"))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(tr("Talking to the ESP8266 bootloader…", "Verbindung mit dem ESP8266-Bootloader…"))
                }
            }
            is FlashState.Writing -> {
                StepHeader(tr("Step 2 · Writing firmware", "Schritt 2 · Firmware schreiben"))
                Text(state.chip, style = MaterialTheme.typography.titleMedium)
                val p = state.progress
                LinearProgressIndicator(progress = { p?.fraction ?: 0f }, modifier = Modifier.fillMaxWidth())
                Text(
                    if (p == null) {
                        tr("Erasing…", "Wird gelöscht…")
                    } else {
                        "${(p.fraction * 100).toInt()} % · ${p.segment}" +
                            (p.etaSeconds?.let { tr(" · about ${it}s left", " · noch etwa ${it} s") } ?: "")
                    },
                )
                Text(tr("Do not unplug the cable. Takes about a minute.", "Kabel nicht abziehen. Dauert etwa eine Minute."), style = MaterialTheme.typography.bodySmall)
            }
            is FlashState.AwaitNormalMode -> {
                val full = setup.mode == InstallMode.FULL
                StepHeader(if (full) tr("Step 3 · Normal mode", "Schritt 3 · Normalmodus") else tr("Board in normal mode", "Board im Normalmodus"))
                state.chip?.let { Text(tr("Firmware written to $it", "Firmware auf $it geschrieben"), color = StatusColors.ok) }
                BoardIllustration(jumperSet = false)
                Text(
                    if (full) {
                        tr(
                            "1. Remove the boot jumper.\n2. Press RST.\n3. Tap Continue.",
                            "1. Boot-Jumper entfernen.\n2. RST drücken.\n3. Auf Weiter tippen.",
                        )
                    } else {
                        tr(
                            "Make sure the boot jumper is removed and the board is powered and running, then tap Continue.",
                            "Stelle sicher, dass der Boot-Jumper entfernt ist und das Board mit Strom versorgt läuft, dann tippe auf Weiter.",
                        )
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = { session.proceed() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Continue", "Weiter")) }
                OutlinedButton(onClick = { session.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel", "Abbrechen")) }
            }
            is FlashState.Installing -> {
                StepHeader(tr("Step 4 · Installing files", "Schritt 4 · Dateien installieren"))
                val current = state.progress.step
                if (current == InstallStep.CHECK) {
                    Text(
                        tr(
                            "Waiting for NodeMCU. The first boot after a firmware write formats the filesystem; this can take up to a minute.",
                            "Warte auf NodeMCU. Der erste Start nach dem Schreiben der Firmware formatiert das Dateisystem; das kann bis zu einer Minute dauern.",
                        ),
                    )
                }
                InstallStep.entries.forEach { step ->
                    val done = step.ordinal < current.ordinal
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when {
                            done -> Icon(Icons.Default.CheckCircle, null, tint = StatusColors.ok)
                            step == current -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            else -> Icon(Icons.Default.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(step.label + if (step == current && state.progress.detail.isNotEmpty()) " (${state.progress.detail})" else "")
                    }
                    if (step == current && state.progress.fraction > 0f) {
                        LinearProgressIndicator(progress = { state.progress.fraction }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            is FlashState.Done -> {
                val ok = state.result.success
                StepHeader(tr("Result", "Ergebnis"))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (ok) StatusColors.ok else MaterialTheme.colorScheme.error, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        when {
                            ok -> tr("The board booted the new code.", "Das Board hat den neuen Code gestartet.")
                            state.result.bootFailed != null -> tr("Boot failed:", "Start fehlgeschlagen:") + "${state.result.bootFailed}"
                            else -> tr("No 'BOOT heap:' within 20 s. Check the log.", "Kein 'BOOT heap:' innerhalb von 20 s. Prüfe das Log.")
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(tr("Boot log (first 20 s)", "Boot-Log (erste 20 s)"), style = MaterialTheme.typography.titleSmall)
                Card(Modifier.fillMaxWidth()) {
                    Text(state.result.bootLog.filter { it == '\n' || it.code in 0x20..0x7E }, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(12.dp))
                }
                // Ends the job (USB adapter released) and leaves the screen.
                Button(onClick = {
                    session.cancel()
                    onClose()
                }, modifier = Modifier.fillMaxWidth()) { Text(tr("Finish", "Fertig")) }
            }
            is FlashState.Failed -> {
                StepHeader(tr("Something went wrong", "Etwas ist schiefgegangen"))
                MessageCard(state.message)
                state.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                Button(onClick = { session.retry() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Retry", "Erneut versuchen")) }
                OutlinedButton(onClick = { shareText(context, "flash-log.txt", log) }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Share log", "Log teilen"))
                }
                OutlinedButton(onClick = { session.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Cancel", "Abbrechen")) }
            }
            FlashState.Idle -> Unit
        }
    }
}

@Composable
private fun StepHeader(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall)
}
