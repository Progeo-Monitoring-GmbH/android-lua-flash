package com.progeo.luaflasher.router

import com.progeo.core.UserFacingException
import com.progeo.lang.tr
import com.progeo.core.security.SecretCipher
import com.progeo.luaflasher.core.FlasherException
import com.progeo.luaflasher.core.config.LuaJson
import com.progeo.luaflasher.data.ProfileStore
import com.progeo.luaflasher.data.SettingsRepository
import com.progeo.luaflasher.data.StoreUnreadableException
import com.progeo.luaflasher.platform.BackgroundWork
import com.progeo.luaflasher.platform.nowIso
import com.progeo.luaflasher.platform.nowMillis
import com.progeo.luaflasher.platform.sizeOf
import com.progeo.luaflasher.platform.writeBytes
import com.progeo.luaflasher.router.wifi.WifiMeter
import com.progeo.luaflasher.router.wifi.WifiProbes
import com.progeo.teltonika.api.DeviceInfo
import com.progeo.teltonika.api.DhcpLease
import com.progeo.teltonika.api.InterfaceStatus
import com.progeo.teltonika.api.ModemStatus
import com.progeo.teltonika.api.RouterApi
import com.progeo.teltonika.api.RouterApiException
import com.progeo.teltonika.api.RouterException
import com.progeo.teltonika.api.RouterLoginException
import com.progeo.teltonika.api.RouterUnreachableException
import com.progeo.teltonika.api.RutosClient
import com.progeo.teltonika.api.Signal
import com.progeo.teltonika.api.WifiRules
import com.progeo.teltonika.credentials.Identity
import com.progeo.teltonika.credentials.LoginCandidate
import com.progeo.teltonika.credentials.LoginOrder
import com.progeo.teltonika.credentials.Passwords
import com.progeo.teltonika.firmware.FirmwareCheck
import com.progeo.teltonika.firmware.FirmwareImage
import com.progeo.teltonika.firmware.FirmwarePolicy
import com.progeo.teltonika.firmware.FirmwareVersion
import com.progeo.teltonika.label.Credentials
import com.progeo.teltonika.label.RouterLabel
import com.progeo.teltonika.tls.CertificateChangedException
import com.progeo.teltonika.tls.CertificatePin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path

enum class Via { WIFI, CABLE }

enum class Phase { IDLE, CONNECTING, CONNECTED, FAILED }

/** The setup checklist (DRAFT.md section 3), in order. */
enum class SetupStep(private val en: String, private val de: String) {
    BACKUP("Backup", "Sicherung"),
    FIRMWARE("Firmware", "Firmware"),
    WIFI("Wi-Fi name and password", "WLAN-Name und Passwort"),
    PASSWORD("Own password", "Eigenes Passwort"),
    MOBILE("Mobile check", "Mobilfunk-Check"),
    REPORT("Report", "Bericht"),
    ;

    val title: String get() = tr(en, de)
}

data class StepLog(val text: String, val ok: Boolean? = null, val detail: String? = null)

data class RouterUi(
    val serial: String? = null,
    val label: RouterLabel? = null,
    val via: Via = Via.WIFI,
    val phase: Phase = Phase.IDLE,
    val log: List<StepLog> = emptyList(),
    /** The last failure, shown until the next action. */
    val error: String? = null,
    /** No stored password works: ask for one. */
    val needsPassword: Boolean = false,
    val message: String? = null,
    /** The running operation. */
    val busy: String? = null,
    val progress: Float? = null,
    val loginKind: LoginCandidate.Kind? = null,
    val device: DeviceInfo? = null,
    val modems: List<ModemStatus> = emptyList(),
    val interfaces: List<InterfaceStatus> = emptyList(),
    val leases: List<DhcpLease> = emptyList(),
    val statusErrors: List<String> = emptyList(),
    val signalHistory: List<Signal> = emptyList(),
    val firmwareImage: FirmwareImage? = null,
    val firmwareCheck: FirmwareCheck? = null,
    val done: Set<SetupStep> = emptySet(),
)

/**
 * One router session at a time: connect (look up → network → certificate → login → identity),
 * show its status, and run the setup steps. App-scoped like [com.progeo.luaflasher.flash.FlashSession],
 * so it survives navigation; [keepAlive] keeps the app running while a session is open (Android:
 * the router service).
 */
class RouterController(
    private val network: RouterNetwork,
    probes: WifiProbes,
    private val keepAlive: (BackgroundWork) -> Unit,
    private val deviceName: String,
    private val scope: CoroutineScope,
    val store: RouterStore,
    val sync: RouterSync,
    private val backend: RouterBackend,
    val firmware: RouterFirmwareStore,
    private val settings: SettingsRepository,
    private val profiles: ProfileStore,
    private val cipher: SecretCipher,
    private val fs: FileSystem,
    private val backupDir: Path,
) {
    private val _state = MutableStateFlow(RouterUi())
    val state: StateFlow<RouterUi> = _state.asStateFlow()

    private var api: RouterApi? = null
    private var job: Job? = null
    private var antennaJob: Job? = null

    /** The path to the open router, for the Wi-Fi measurement (null when not connected). */
    private var target: WifiTarget? = null

    private class WifiTarget(val link: RouterLink, val host: String, val ssid: String?)

    /** The Wi-Fi measurement of the open router ([startWifiMeasurement]). */
    val wifi = WifiMeter(probes, scope)

    val isOpen: Boolean get() = _state.value.phase != Phase.IDLE

    private val serial: String
        get() = _state.value.serial ?: throw RouterException(tr("No router open.", "Kein Router geöffnet."))
    private val record: RouterRecord
        get() = store.get(serial)
            ?: throw RouterException(tr("The router's record is missing.", "Der Datensatz des Routers fehlt."))
    private val routerApi: RouterApi
        get() = api ?: throw RouterException(tr("Not connected to the router.", "Nicht mit dem Router verbunden."))

    // --- session ---

    /** Opens the router from a scanned label (any of the three codes). */
    fun open(label: RouterLabel, via: Via) = start(RouterUi(serial = label.serial, label = label, via = via))

    /** Opens a router the phone already knows. */
    fun openKnown(serial: String, via: Via) = start(RouterUi(serial = serial, via = via))

    /** An operation runs (e.g. a firmware installation): the session must not be replaced or closed. */
    val isBusy: Boolean get() = job?.isActive == true

    private fun start(initial: RouterUi) {
        if (isBusy && _state.value.phase != Phase.IDLE) {
            // Never cut off a running operation; the screen shows the open session instead.
            _state.update {
                it.copy(
                    message = tr(
                        "Finish or wait for the open router (${it.serial}) first.",
                        "Schließ erst den offenen Router (${it.serial}) ab oder warte auf ihn.",
                    ),
                )
            }
            return
        }
        stopJobs()
        api = null
        target = null
        wifi.stop()
        wifi.discard()
        _state.value = initial.copy(phase = Phase.CONNECTING)
        keepAlive(BackgroundWork.ROUTER)
        launchOp(connecting) { connect(manual = null) }
    }

    fun retry(via: Via = _state.value.via) {
        _state.update { it.copy(via = via, phase = Phase.CONNECTING, needsPassword = false) }
        launchOp(connecting) { connect(manual = null) }
    }

    /** Tries a typed password (when none of the stored ones works). */
    fun submitPassword(password: String) {
        _state.update { it.copy(phase = Phase.CONNECTING, needsPassword = false) }
        launchOp(connecting) { connect(manual = password) }
    }

    private val connecting: String get() = tr("Connecting", "Verbinde")

    fun close() {
        stopJobs()
        wifi.stop()
        val old = api
        api = null
        target = null
        scope.launch { runCatching { old?.client?.logout() } }
        network.release()
        _state.value = RouterUi()
    }

    /**
     * Removes the router from this phone, with its unsent changes; the backend keeps its record.
     * Closes it first if it is open.
     */
    fun forget(serial: String) {
        if (_state.value.serial == serial) close()
        scope.launch {
            try {
                store.delete(serial)
            } catch (e: StoreUnreadableException) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    private fun stopJobs() {
        antennaJob?.cancel()
        antennaJob = null
        job?.cancel()
        job = null
    }

    fun dismissMessage() = _state.update { it.copy(message = null, error = null) }

    // --- connecting ---

    private suspend fun connect(manual: String?) {
        _state.update { it.copy(phase = Phase.CONNECTING, log = emptyList(), error = null) }
        val label = _state.value.label
        val serial = serial

        step(tr("Looking up router $serial", "Suche Router $serial")) {
            val known = sync.lookup(serial)
            when {
                known == null && label?.hasAccess == true -> {
                    store.update(serial, OutboxOp.SaveRecord(serial), OutboxOp.SaveCredentials(serial)) { newRecord(label) }
                    tr(
                        "New router: using the factory login from its label.",
                        "Neuer Router: nutze die Werks-Anmeldung von seinem Etikett.",
                    )
                }
                known == null -> throw RouterException(
                    tr(
                        "This router is not known yet. Scan the code on the device label (not the box) to set it up.",
                        "Dieser Router ist noch nicht bekannt. Scann den Code auf dem Geräte-Etikett (nicht auf der " +
                            "Verpackung), um ihn einzurichten.",
                    ),
                )
                label?.login != null && known.factoryPassword == null -> {
                    store.update(serial, OutboxOp.SaveCredentials(serial)) {
                        it!!.copy(factoryPassword = label.login!!.password, factoryAccess = it.factoryAccess ?: label.access())
                    }
                    tr("Known router.", "Bekannter Router.")
                }
                else -> if (store.hasPending(serial)) {
                    tr("Known router (changes not on the server yet).", "Bekannter Router (Änderungen noch nicht auf dem Server).")
                } else {
                    tr("Known router.", "Bekannter Router.")
                }
            }
        }

        connectAndLogin(manual)
        _state.update { it.copy(phase = Phase.CONNECTED) }
        loadStatus()
        val r = record
        if (r.onFactoryPassword) {
            _state.update {
                it.copy(
                    message = tr(
                        "The router still uses its factory password. Set its own password (setup step \"Own password\").",
                        "Der Router nutzt noch sein Werkspasswort. Setz ein eigenes Passwort (Einrichtungsschritt " +
                            "\"Eigenes Passwort\").",
                    ),
                )
            }
        }
        if (r.password != null && !r.onFactoryPassword) markDone(SetupStep.PASSWORD)
    }

    /** Network, certificate, login, identity. Updates the record with what was learned. */
    private suspend fun connectAndLogin(manual: String?) {
        val label = _state.value.label
        val via = _state.value.via
        var rec = record

        val joining = if (via == Via.CABLE) {
            tr("Using the network cable", "Nutze das Netzwerkkabel")
        } else {
            tr("Joining the router's Wi-Fi", "Verbinde mit dem WLAN des Routers")
        }
        val (link, usedAccess) = step(joining) {
            joinNetwork(rec, label, via)
        }
        val host = link.gateway ?: usedAccess?.lanIp ?: rec.access?.lanIp ?: DEFAULT_ROUTER_IP

        var pin = CertificatePin(rec.certFingerprint)
        var client = RutosClient("https://$host/", network.httpClient(link, pin), pin = pin)
        val candidate = step(tr("Logging in at $host", "Anmeldung bei $host")) {
            try {
                login(client, rec, manual, factoryOnly = false)
            } catch (e: CertificateChangedException) {
                // A reset router has a new certificate. Trust it again only with the factory login
                // from a label scanned just now.
                if (label?.login == null) throw e
                pin = CertificatePin(null)
                client = RutosClient("https://$host/", network.httpClient(link, pin), pin = pin)
                login(client, rec, manual = null, factoryOnly = true).also {
                    note(
                        tr(
                            "The certificate changed (router reset?). Trusted again after the factory login.",
                            "Das Zertifikat hat sich geändert (Router zurückgesetzt?). Nach der Werks-Anmeldung wieder " +
                                "vertraut.",
                        ),
                    )
                }
            }
        }
        val api = RouterApi(client)

        val device = step(tr("Checking the router's identity", "Prüfe die Identität des Routers")) {
            val device = api.device()
            when (val id = Identity.check(serial, rec.mac ?: label?.mac, device)) {
                is Identity.Result.Mismatch -> {
                    runCatching { client.logout() }
                    throw RouterException(
                        tr(
                            "This is not the scanned router (expected ${id.expected}, found ${id.found}). " +
                                "Check which Wi-Fi the phone joined.",
                            "Das ist nicht der gescannte Router (erwartet ${id.expected}, gefunden ${id.found}). " +
                                "Prüf, mit welchem WLAN das Handy verbunden ist.",
                        ),
                    )
                }
                is Identity.Result.Unknown -> note(id.reason)
                Identity.Result.Match -> Unit
            }
            device
        }

        rec = store.update(serial, OutboxOp.SaveRecord(serial), OutboxOp.SaveCredentials(serial)) { old ->
            var r = old!!.copy(
                certFingerprint = pin.seen ?: old.certFingerprint,
                model = device.modelName ?: old.model,
                productCode = device.productCode ?: old.productCode,
                mac = old.mac ?: device.mac,
                firmware = device.firmware ?: old.firmware,
                lastSeen = now(),
                username = candidate.credentials.username,
            )
            when (candidate.kind) {
                LoginCandidate.Kind.PENDING -> r = r.copy(password = candidate.credentials.password, pendingPassword = null)
                LoginCandidate.Kind.MANUAL -> r = r.copy(password = candidate.credentials.password)
                LoginCandidate.Kind.FACTORY -> if (r.password != null && r.password != candidate.credentials.password) {
                    r = r.copy(password = null) // the router was reset to factory settings
                }
                LoginCandidate.Kind.CURRENT -> Unit
            }
            if (usedAccess != null && usedAccess == r.pendingAccess) r = r.copy(access = usedAccess, pendingAccess = null)
            if (usedAccess != null && r.access == null && usedAccess != r.factoryAccess) r = r.copy(access = usedAccess)
            r
        }
        if (candidate.kind == LoginCandidate.Kind.FACTORY && rec.password == null && store.get(serial)?.factoryPassword != null) {
            note(tr("Logged in with the factory password.", "Mit dem Werkspasswort angemeldet."))
        }
        this.api = api
        target = WifiTarget(link, host, usedAccess?.ssid ?: rec.access?.ssid)
        _state.update { it.copy(loginKind = candidate.kind, device = device) }
        scope.launch { sync.flush() }
    }

    private suspend fun joinNetwork(rec: RouterRecord, label: RouterLabel?, via: Via): Pair<RouterLink, RouterAccess?> {
        if (via == Via.CABLE) return network.cable() to null
        val options = listOfNotNull(rec.pendingAccess, rec.access, rec.factoryAccess, label?.access())
            .filter { !it.ssid.isNullOrBlank() }
            .distinctBy { it.ssid to it.wifiKey }
        if (options.isEmpty()) {
            throw RouterException(
                tr(
                    "The router's Wi-Fi is not known. Scan its device label, or connect a network cable.",
                    "Das WLAN des Routers ist nicht bekannt. Scann sein Geräte-Etikett oder schließ ein Netzwerkkabel an.",
                ),
            )
        }
        var last: Exception? = null
        for (option in options) {
            try {
                return network.joinWifi(option.ssid!!, option.wifiKey, timeoutMs = 45_000) to option
            } catch (e: RouterWifiException) {
                last = e
            }
        }
        throw last!!
    }

    private suspend fun login(client: RutosClient, rec: RouterRecord, manual: String?, factoryOnly: Boolean): LoginCandidate {
        val factory = rec.factoryPassword?.let { Credentials(rec.username, it) }
        var candidates = LoginOrder.candidates(rec.username, rec.password, rec.pendingPassword, factory, _state.value.label)
        if (manual != null) candidates = listOf(LoginCandidate(Credentials(rec.username, manual), LoginCandidate.Kind.MANUAL)) + candidates
        if (factoryOnly) candidates = candidates.filter { it.kind == LoginCandidate.Kind.FACTORY }
        for (c in candidates) {
            try {
                client.login(c.credentials)
                return c
            } catch (e: RouterLoginException) {
                continue
            }
        }
        _state.update { it.copy(needsPassword = true) }
        throw RouterException(
            if (candidates.isEmpty()) {
                tr(
                    "No password is known for this router. Enter it, or scan its device label.",
                    "Für diesen Router ist kein Passwort bekannt. Gib es ein oder scann sein Geräte-Etikett.",
                )
            } else {
                tr(
                    "None of the known passwords works. Enter the current password, or reset the router and scan its label.",
                    "Keines der bekannten Passwörter funktioniert. Gib das aktuelle Passwort ein oder setz den Router " +
                        "zurück und scann sein Etikett.",
                )
            },
        )
    }

    /** Drops the session and connects again, retrying for up to [maxWaitMs] (reboots take minutes). */
    private suspend fun reconnect(maxWaitMs: Long, firstDelayMs: Long) {
        wifi.stop()
        api = null
        target = null
        network.release()
        delay(firstDelayMs)
        val deadline = nowMillis() + maxWaitMs
        var last: Exception? = null
        while (nowMillis() < deadline) {
            try {
                connectAndLogin(manual = null)
                loadStatus()
                return
            } catch (e: RouterUnreachableException) {
                last = e
            } catch (e: RouterWifiException) {
                last = e
            } catch (e: RouterApiException) {
                // The web server answers with errors while the router is still starting.
                last = e
            }
            network.release()
            delay(15_000)
        }
        _state.update { it.copy(phase = Phase.FAILED) }
        throw RouterException(
            tr(
                "The router did not come back. Check its lights, then use Retry.",
                "Der Router ist nicht zurückgekommen. Prüf seine LEDs und versuch es dann erneut.",
            ),
            last?.message,
        )
    }

    // --- status ---

    fun refresh() = launchOp(tr("Reading status", "Lese Status")) { loadStatus() }

    private suspend fun loadStatus() {
        val api = routerApi
        val errors = ArrayList<String>()
        suspend fun <T> part(what: String, block: suspend () -> T): T? = try {
            block()
        } catch (e: RouterException) {
            errors += "$what: ${e.userMessage}"
            null
        }
        val device = part(tr("Device", "Gerät")) { api.device() }
        val modems = part(tr("Mobile", "Mobilfunk")) { api.modems() }
        val interfaces = part(tr("Interfaces", "Schnittstellen")) { api.interfaces() }
        val leases = part("DHCP") { api.dhcpLeases() }
        _state.update { s ->
            s.copy(
                device = device ?: s.device,
                modems = modems ?: s.modems,
                interfaces = interfaces ?: s.interfaces,
                leases = leases ?: s.leases,
                statusErrors = errors,
            )
        }
    }

    /** Antenna mode: reads the signal every 1.5 s while [on]. */
    fun antenna(on: Boolean) {
        antennaJob?.cancel()
        antennaJob = null
        if (!on) return
        antennaJob = scope.launch {
            while (isActive) {
                val api = api ?: break
                runCatching { api.modems() }.onSuccess { modems ->
                    val signal = modems.firstOrNull { it.signal.rsrp != null || it.signal.rssi != null }?.signal
                    _state.update { s ->
                        s.copy(modems = modems, signalHistory = (s.signalHistory + listOfNotNull(signal)).takeLast(HISTORY))
                    }
                }
                delay(1_500)
            }
        }
    }

    /**
     * Starts measuring the router's Wi-Fi from the phone (screen "Wi-Fi quality"). Only over Wi-Fi:
     * over the cable there is nothing to measure.
     */
    fun startWifiMeasurement() {
        val t = target ?: throw RouterException(tr("Not connected to the router.", "Nicht mit dem Router verbunden."))
        if (t.link.viaCable) {
            throw RouterException(
                tr(
                    "Connected by cable: connect over the router's Wi-Fi to measure it.",
                    "Per Kabel verbunden: verbinde dich über das WLAN des Routers, um es zu messen.",
                ),
            )
        }
        wifi.start(serial, t.link, t.host, t.ssid)
    }

    fun stopWifiMeasurement() = wifi.stop()

    // --- setup steps ---

    fun backup() = launchOp(tr("Saving a backup", "Speichere eine Sicherung")) {
        val file = doBackup()
        val kb = fs.sizeOf(file) / 1024
        _state.update {
            it.copy(
                message = tr(
                    "Backup saved ($kb KB). It goes to the server when online.",
                    "Sicherung gespeichert ($kb KB). Sie geht an den Server, sobald du online bist.",
                ),
            )
        }
    }

    private suspend fun doBackup(): Path {
        val bytes = routerApi.backup()
        val created = now()
        val dir = backupDir / serial
        val file = dir / "backup-$serial-${created.replace(":", "").replace("-", "")}.tar.gz"
        withContext(Dispatchers.IO) {
            fs.createDirectories(dir)
            fs.writeBytes(file, bytes)
        }
        store.enqueue(OutboxOp.Backup(serial, created, file.toString()))
        scope.launch { sync.flush() }
        markDone(SetupStep.BACKUP)
        return file
    }

    fun checkFirmware() = launchOp(tr("Checking firmware", "Prüfe Firmware")) {
        val base = settings.current().baseUrl
        val channel = runCatching { firmware.sync(base) }.getOrNull() ?: firmware.channel.value
            ?: throw RouterException(
                tr(
                    "No router firmware list on the phone. Sync once with internet.",
                    "Keine Router-Firmware-Liste auf dem Handy. Synchronisiere einmal mit Internet.",
                ),
            )
        val device = _state.value.device ?: routerApi.device()
        val model = device.modelName ?: record.model
        // Without a model, the family of the running firmware (RUT2M, RUT9M) picks the image.
        val family = device.firmwareVersion?.family
        val image = when {
            model != null -> channel.approvedFor(model, device.productCode ?: record.productCode)
                ?: throw RouterException(
                    tr("No firmware is approved for the $model yet.", "Für den $model ist noch keine Firmware freigegeben."),
                )
            family != null -> channel.approvedForFamily(family)
                ?: throw RouterException(
                    tr(
                        "No firmware is approved for $family routers yet.",
                        "Für $family-Router ist noch keine Firmware freigegeben.",
                    ),
                )
            else -> throw RouterException(
                tr(
                    "The router reported neither its model nor its firmware version.",
                    "Der Router hat weder sein Modell noch seine Firmware-Version gemeldet.",
                ),
            )
        }
        val check = FirmwarePolicy.check(image, model, device.firmwareVersion)
        _state.update { it.copy(firmwareImage = image, firmwareCheck = check) }
        if (check == FirmwareCheck.AlreadyInstalled) markDone(SetupStep.FIRMWARE)
    }

    fun installFirmware() = launchOp(tr("Updating firmware", "Aktualisiere Firmware")) {
        val image = _state.value.firmwareImage
            ?: throw RouterException(tr("Check the firmware first.", "Prüf zuerst die Firmware."))
        if (_state.value.firmwareCheck !is FirmwareCheck.Ok) {
            throw RouterException(
                tr(
                    "This firmware cannot be installed on this router.",
                    "Diese Firmware kann auf diesem Router nicht installiert werden.",
                ),
            )
        }
        antenna(false)
        busy(tr("Downloading ${image.version}", "Lade ${image.version} herunter"))
        val file = firmware.download(settings.current().baseUrl, image) { done, total -> progress(done, total) }
        // No backup first: the routers are fresh, and the upgrade keeps the settings anyway.
        busy(tr("Uploading the firmware to the router", "Lade die Firmware auf den Router hoch"))
        val uploaded = routerApi.uploadFirmware(file, fs) { sent, total -> progress(sent, total) }
        busy(tr("The router checks the firmware", "Der Router prüft die Firmware"))
        _state.update { it.copy(progress = null) }
        val verified = try {
            routerApi.verifyFirmware()
        } catch (e: RouterApiException) {
            // Older firmware checks during the upload only.
            if (e.notImplemented) uploaded else throw e
        }
        val problem = verified.problem
            ?: (verified.sha256 ?: uploaded.sha256)?.takeIf { !it.equals(image.sha256, ignoreCase = true) }
                ?.let {
                    tr(
                        "The file on the router differs from the downloaded one. Try again.",
                        "Die Datei auf dem Router weicht von der heruntergeladenen ab. Versuch es erneut.",
                    )
                }
        if (problem != null) {
            runCatching { routerApi.deleteUploadedFirmware() }
            throw RouterException(problem)
        }
        busy(tr("Starting the installation", "Starte die Installation"))
        try {
            routerApi.upgradeFirmware(keepSettings = true)
        } catch (e: RouterUnreachableException) {
            // The router may drop the connection as soon as it starts installing.
        }
        busy(
            tr(
                "The router installs the firmware and restarts. This takes several minutes. Do not unplug it.",
                "Der Router installiert die Firmware und startet neu. Das dauert einige Minuten. Zieh nicht den Stecker.",
            ),
        )
        _state.update { it.copy(progress = null) }
        reconnect(maxWaitMs = 12 * 60_000L, firstDelayMs = 90_000)
        val now = _state.value.device?.firmwareVersion
        val target = image.parsedVersion
        if (now == null || target == null || now.compareTo(target) != 0) {
            val wanted = target?.short ?: image.version
            throw RouterException(
                if (now == null) {
                    tr(
                        "The router reports an unknown version instead of $wanted.",
                        "Der Router meldet eine unbekannte Version statt $wanted.",
                    )
                } else {
                    tr(
                        "The router reports ${now.short} instead of $wanted.",
                        "Der Router meldet ${now.short} statt $wanted.",
                    )
                },
            )
        }
        _state.update {
            it.copy(
                firmwareCheck = FirmwareCheck.AlreadyInstalled,
                message = tr("Firmware ${now.short} installed.", "Firmware ${now.short} installiert."),
            )
        }
        markDone(SetupStep.FIRMWARE)
    }

    /**
     * New Wi-Fi name and password. Stored as pending (phone, then server) before the router gets
     * them, so a crash cannot lose the way back in; confirmed after reading them back from the
     * router. Over Wi-Fi the connection drops and the app reconnects with the new values.
     */
    fun setWifi(newSsid: String, newKey: String) = launchOp(tr("Setting the Wi-Fi", "Setze das WLAN")) {
        WifiRules.problem(newSsid, newKey)?.let { throw RouterException(it) }
        antenna(false)
        val lanIp = (record.access ?: record.factoryAccess)?.lanIp
        val wanted = RouterAccess(newSsid, newKey, lanIp)
        store.update(serial, OutboxOp.SaveRecord(serial), OutboxOp.SaveCredentials(serial)) { it!!.copy(pendingAccess = wanted) }
        sync.flush()
        try {
            routerApi.setWifi(newSsid, newKey)
        } catch (e: RouterUnreachableException) {
            // The router may reload its Wi-Fi before it answers; reading back below tells.
        } catch (e: RouterException) {
            // Nothing changed on the router: forget the pending values again.
            store.update(serial, OutboxOp.SaveRecord(serial), OutboxOp.SaveCredentials(serial)) { it!!.copy(pendingAccess = null) }
            throw e
        }
        if (_state.value.via == Via.WIFI) {
            busy(tr("Reconnecting with the new Wi-Fi \"$newSsid\"", "Verbinde neu mit dem neuen WLAN \"$newSsid\""))
            reconnect(maxWaitMs = 3 * 60_000L, firstDelayMs = 8_000)
        }
        val kept = routerApi.wifiInterfaces().filter { it.isAccessPoint && it.ssid != newSsid }
        if (kept.isNotEmpty()) {
            val old = kept.first().ssid
            throw RouterException(
                tr(
                    "The router kept the Wi-Fi name \"$old\". Try again.",
                    "Der Router hat den WLAN-Namen \"$old\" behalten. Versuch es erneut.",
                ),
            )
        }
        store.update(serial, OutboxOp.SaveRecord(serial), OutboxOp.SaveCredentials(serial)) {
            it!!.copy(access = wanted, pendingAccess = null)
        }
        val onServer = sync.flush()
        markDone(SetupStep.WIFI)
        _state.update {
            it.copy(
                message = tr("Wi-Fi \"$newSsid\" set. ", "WLAN \"$newSsid\" gesetzt. ") +
                    if (onServer) {
                        tr("Name and password are stored on the server.", "Name und Passwort sind auf dem Server gespeichert.")
                    } else {
                        tr(
                            "Name and password go to the server when the phone is online.",
                            "Name und Passwort gehen an den Server, sobald das Handy online ist.",
                        )
                    },
            )
        }
    }

    /**
     * Two-phase password change: the new password is stored (phone, then server) as pending
     * before the router gets it, and only marked confirmed after a login with it.
     */
    fun rotatePassword() = launchOp(tr("Setting a new password", "Setze ein neues Passwort")) {
        val rec = record
        val new = Passwords.generate()
        store.update(serial, OutboxOp.SaveCredentials(serial)) { it!!.copy(pendingPassword = new) }
        sync.flush()
        routerApi.changePassword(rec.username, new)
        routerApi.client.login(Credentials(rec.username, new))
        store.update(serial, OutboxOp.SaveCredentials(serial)) { it!!.copy(password = new, pendingPassword = null) }
        val onServer = sync.flush()
        _state.update { it.copy(loginKind = LoginCandidate.Kind.CURRENT) }
        markDone(SetupStep.PASSWORD)
        _state.update {
            it.copy(
                message = if (onServer) {
                    tr("New password set and stored on the server.", "Neues Passwort gesetzt und auf dem Server gespeichert.")
                } else {
                    tr(
                        "New password set and stored on the phone. It goes to the server when the phone is online.",
                        "Neues Passwort gesetzt und auf dem Handy gespeichert. Es geht an den Server, sobald das Handy " +
                            "online ist.",
                    )
                },
            )
        }
    }

    fun mobileCheck() = launchOp(tr("Checking the mobile connection", "Prüfe die Mobilfunkverbindung")) {
        loadStatus()
        val checks = MobileChecks.of(_state.value.modems, _state.value.interfaces)
        if (checks.all { it.ok == true }) markDone(SetupStep.MOBILE)
    }

    /** [withWifi]: attach the last finished Wi-Fi measurement of this router, if there is one. */
    fun sendReport(note: String, withWifi: Boolean = true) = launchOp(tr("Sending the report", "Sende den Bericht")) {
        loadStatus()
        val s = _state.value
        val rec = record
        val report = buildJsonObject {
            put("serial", rec.serial)
            put("created", now())
            put("model", rec.model)
            put("product_code", rec.productCode)
            put("imei", rec.imei)
            put("mac", rec.mac)
            put("firmware", s.device?.firmware ?: rec.firmware)
            put("wifi_ssid", (rec.access ?: rec.factoryAccess)?.ssid)
            put("template_id", rec.templateId)
            rec.templateVersion?.let { put("template_version", it) }
            put("own_password", !rec.onFactoryPassword)
            put("steps_done", buildJsonArray { s.done.forEach { add(JsonPrimitive(it.name.lowercase())) } })
            put("modems", buildJsonArray {
                s.modems.forEach { m ->
                    add(buildJsonObject {
                        put("operator", m.operator)
                        put("technology", m.technology)
                        put("band", m.band)
                        m.signal.rssi?.let { put("rssi", it) }
                        m.signal.rsrp?.let { put("rsrp", it) }
                        m.signal.rsrq?.let { put("rsrq", it) }
                        m.signal.sinr?.let { put("sinr", it) }
                        put("quality", m.signal.quality.name.lowercase())
                        put("iccid", m.iccid)
                        put("sim_state", m.simState)
                    })
                }
            })
            put("dhcp_clients", s.leases.size)
            put("phone", deviceName)
            if (note.isNotBlank()) put("note", note.trim())
            if (withWifi) wifi.recordingOf(rec.serial)?.let { put("wifi_measurement", it.toJson()) }
        }
        store.enqueue(OutboxOp.Report(serial, report))
        val sent = sync.flush()
        markDone(SetupStep.REPORT)
        _state.update {
            it.copy(
                message = if (sent) {
                    tr("Report sent.", "Bericht gesendet.")
                } else {
                    tr(
                        "Report saved. It goes to the server when the phone is online.",
                        "Bericht gespeichert. Er geht an den Server, sobald das Handy online ist.",
                    )
                },
            )
        }
    }

    fun reboot() = launchOp(tr("Restarting the router", "Starte den Router neu")) {
        antenna(false)
        try {
            routerApi.reboot()
        } catch (e: RouterUnreachableException) {
            // may drop the connection right away
        }
        busy(tr("Waiting for the router to restart", "Warte auf den Neustart des Routers"))
        reconnect(maxWaitMs = 5 * 60_000L, firstDelayMs = 45_000)
        _state.update { it.copy(message = tr("The router is back.", "Der Router ist wieder da.")) }
    }

    /** Writes the router's Wi-Fi into a microBOX profile (`wifi.ssid`, `wifi.pwd`). */
    fun copyWifiToProfile(profileId: String) = launchOp(tr("Updating the microBOX profile", "Aktualisiere das microBOX-Profil")) {
        val wifi = RouterWifi.of(record)
            ?: throw RouterException(tr("The router's Wi-Fi is not known.", "Das WLAN des Routers ist nicht bekannt."))
        val profile = RouterWifi.link(profiles, profileId, wifi)
        _state.update {
            it.copy(
                message = tr(
                    "Profile ${profile.name} now uses the Wi-Fi \"${wifi.ssid}\".",
                    "Profil ${profile.name} nutzt jetzt das WLAN \"${wifi.ssid}\".",
                ),
            )
        }
    }

    /**
     * Before driving to a site: send the outbox, refresh every router on the phone, fetch the
     * firmware list and the approved images for these models, and cache the configurations.
     */
    fun prepareOffline() = launchOp(tr("Syncing routers", "Synchronisiere Router")) {
        sync.flush()
        val refreshed = sync.refreshAll()
        val base = settings.current().baseUrl
        busy(tr("Fetching the firmware list", "Hole die Firmware-Liste"))
        var images = 0
        firmware.sync(base)?.let { channel ->
            store.routers.value
                .mapNotNull { r -> r.model?.let { channel.approvedFor(it, r.productCode) } }
                .distinctBy { it.id }
                .forEach { image ->
                    busy(tr("Downloading ${image.version}", "Lade ${image.version} herunter"))
                    firmware.download(base, image) { done, total -> progress(done, total) }
                    images++
                }
            firmware.prune()
        }
        val waiting = store.outbox.value.size
        _state.update {
            it.copy(
                message = tr(
                    "$refreshed routers updated, $images firmware images on the phone",
                    "$refreshed Router aktualisiert, $images Firmware-Images auf dem Handy",
                ) + if (waiting > 0) {
                    tr(", $waiting changes wait for the server.", ", $waiting Änderungen warten auf den Server.")
                } else {
                    "."
                },
            )
        }
    }

    // --- helpers ---

    private fun launchOp(text: String, block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update { it.copy(busy = text, error = null, message = null, progress = null) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = messageOf(e)
                _state.update { it.copy(error = message, phase = if (it.phase == Phase.CONNECTING) Phase.FAILED else it.phase) }
            } finally {
                _state.update { it.copy(busy = null, progress = null) }
            }
        }
    }

    private fun busy(text: String) = _state.update { it.copy(busy = text, progress = null) }

    private fun progress(done: Long, total: Long) =
        _state.update { it.copy(progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null) }

    private fun markDone(step: SetupStep) = _state.update { it.copy(done = it.done + step) }

    private suspend fun <T> step(text: String, block: suspend () -> T): T {
        _state.update { it.copy(log = it.log + StepLog(text)) }
        return try {
            val result = block()
            finishStep(ok = true, detail = result as? String)
            result
        } catch (e: Exception) {
            finishStep(ok = false, detail = if (e is CancellationException) null else messageOf(e))
            throw e
        }
    }

    private fun finishStep(ok: Boolean, detail: String?) = _state.update { s ->
        val last = s.log.lastOrNull() ?: return@update s
        s.copy(log = s.log.dropLast(1) + last.copy(ok = ok, detail = detail ?: last.detail))
    }

    private fun note(text: String) = _state.update { s ->
        val last = s.log.lastOrNull() ?: return@update s
        s.copy(log = s.log.dropLast(1) + last.copy(detail = listOfNotNull(last.detail, text).joinToString(" ")))
    }

    private fun newRecord(label: RouterLabel) = RouterRecord(
        serial = label.serial,
        imei = label.imei,
        mac = label.mac,
        batch = label.batch,
        username = label.login!!.username,
        factoryPassword = label.login!!.password,
        factoryAccess = label.access(),
        lastSeen = now(),
    )

    private fun RouterLabel.access(): RouterAccess? = wifi?.let { RouterAccess(it.ssid, it.passphrase, null) }

    companion object {
        const val DEFAULT_ROUTER_IP = "192.168.1.1"
        private const val HISTORY = 120

        fun now(): String = nowIso()

        fun messageOf(e: Throwable): String = when (e) {
            is RouterException -> e.userMessage
            is FlasherException -> e.userMessage
            is UserFacingException -> e.userMessage
            else -> e.message ?: e.toString()
        }
    }
}

/** One line of the mobile check. [ok] null: unknown. */
data class CheckItem(val title: String, val ok: Boolean?, val detail: String?)

object MobileChecks {
    fun of(modems: List<ModemStatus>, interfaces: List<InterfaceStatus>): List<CheckItem> {
        val m = modems.firstOrNull { it.simState != null || it.operator != null } ?: modems.firstOrNull()
            ?: return listOf(CheckItem("Modem", false, tr("The router reports no modem.", "Der Router meldet kein Modem.")))
        val sim = m.simState
        val simOk = sim?.let { s -> !s.contains("not", true) && !s.contains("absent", true) && !s.contains("error", true) }
        val pin = m.pinState
        // `pinstate` per the API spec: Inserted | Not ready | Required PIN, X attempts left |
        // Required PUK, … | Not inserted | SIM failure | Busy | PUK. "Inserted" means unlocked.
        val pinOk = pin?.trim()?.lowercase()?.let { p ->
            when {
                p == "inserted" || p == "ok" || p == "ready" -> true
                p.contains("required") || p.contains("puk") || p.contains("not") || p.contains("failure") -> false
                else -> null // e.g. "Busy": unknown for now
            }
        }
        // `netstate`: Not registered | Registered, home | Searching | Denied | Unknown | Roaming.
        val registered = m.registration?.trim()?.lowercase()?.let { r ->
            when {
                r.startsWith("registered") || r == "roaming" -> true
                r == "unknown" -> null
                else -> false
            }
        } ?: (m.operator != null)
        val signalOk = m.signal.quality.ordinal <= com.progeo.teltonika.api.SignalQuality.FAIR.ordinal
        val mobile = interfaces.filter { i -> i.name.startsWith("mob", true) || i.protocol?.contains("wwan", true) == true || i.protocol == "qmi" || i.protocol == "ncm" }
        val dataOk = if (mobile.isEmpty()) null else mobile.any { it.up == true && it.ipv4 != null }
        return listOf(
            CheckItem(tr("SIM card", "SIM-Karte"), simOk, sim),
            CheckItem("SIM PIN", pinOk, pin),
            CheckItem(
                tr("Registered in the network", "Im Netz angemeldet"),
                registered,
                listOfNotNull(m.operator, m.technology, m.band).joinToString(" · ").ifEmpty { m.registration },
            ),
            CheckItem("Signal", signalOk, m.signal.quality.label + (m.signal.rsrp?.let { " · RSRP $it dBm" } ?: "")),
            CheckItem(
                tr("Mobile data", "Mobile Daten"),
                dataOk,
                mobile.firstOrNull { it.ipv4 != null }?.ipv4 ?: mobile.firstOrNull()?.name,
            ),
        )
    }
}

/** Shown in the app: "07.06.1" etc. */
fun String?.firmwareShort(): String? = this?.let { FirmwareVersion.parse(it)?.short ?: it }

/** A secret for display: all but the last two characters hidden. */
fun mask(secret: String?): String = when {
    secret.isNullOrEmpty() -> "–"
    secret.length <= 4 -> "••••"
    else -> "•".repeat(secret.length - 2) + secret.takeLast(2)
}
