package com.progeo.luaflasher.ui.config

import com.progeo.lang.tr

/**
 * Short explanations of the `device_config.lua` settings for the help dialog of the config cards,
 * after the firmware's README (LUA_WLAN). Getters, so the texts follow a language change.
 * Settings without an entry fall back to the template's comment.
 */
object ConfigHelp {
    /** What the section is for, shown above its settings. */
    fun section(name: String): String? = when (name) {
        "wifi" -> tr("The Wi-Fi the device joins.", "Das WLAN, in das sich das Gerät einwählt.")
        "device" -> tr("How the device is identified in the portal.", "Woran das Gerät im Portal erkannt wird.")
        "measurement" -> tr("How and how often the device measures.", "Wie und wie oft das Gerät misst.")
        "control" -> tr(
            "The server that receives the measurements and sends commands to the device.",
            "Der Server, der die Messungen bekommt und dem Gerät Befehle schickt.",
        )
        "portal" -> tr(
            "The device's own setup network, opened when it cannot join its Wi-Fi.",
            "Das eigene Einrichtungsnetz des Geräts. Es öffnet sich, wenn das Gerät nicht in sein WLAN kommt.",
        )
        ROUTER -> tr(
            "Login of the router on site, kept with the profile for the installation.",
            "Zugang zum Router vor Ort, mit dem Profil für die Installation hinterlegt.",
        )
        else -> null
    }

    /** The explanation of setting [key] in [section], or null if there is none. */
    fun field(section: String, key: String): String? = when ("$section.$key") {
        "wifi.ssid" -> tr("Name of the Wi-Fi network.", "Name des WLANs.")
        "wifi.pwd" -> tr("Password of the Wi-Fi network. Empty for an open network.", "Passwort des WLANs. Leer bei einem offenen Netz.")
        "wifi.portal_after_sec" -> tr(
            "Seconds after start without a connection until the device opens its setup network. 0: never. Default 180.",
            "Sekunden nach dem Start ohne Verbindung, bis das Gerät sein Einrichtungsnetz öffnet. 0: nie. Standard 180.",
        )

        "device.model" -> tr("Device type, e.g. smartex mx. For identification only.", "Gerätetyp, z. B. smartex mx. Nur zur Kennzeichnung.")
        "device.version" -> tr("Version of the device (year.month). For identification only.", "Stand des Geräts (Jahr.Monat). Nur zur Kennzeichnung.")
        "device.project_id" -> tr(
            "Project number in the portal. The device sends its measurements to this project.",
            "Projektnummer im Portal. Das Gerät schickt seine Messungen an dieses Projekt.",
        )
        "device.device_hash" -> tr(
            "The device's ID in the portal. Also part of the name of its setup network (Setup-…).",
            "Kennung des Geräts im Portal. Steckt auch im Namen seines Einrichtungsnetzes (Setup-…).",
        )

        "measurement.interval_sec" -> tr(
            "Time between two measurements. At least 60 s.",
            "Zeit zwischen zwei Messungen. Mindestens 60 s.",
        )
        "measurement.pulldown_resistance" -> tr(
            "Pull-down resistor on the sensor channels; sets the measuring range. Usually 100k.",
            "Pulldown-Widerstand an den Sensorkanälen; legt den Messbereich fest. Meist 100k.",
        )
        "measurement.sensors" -> tr(
            "Number of sensor channels to measure (16 per multiplexer).",
            "Anzahl der Sensorkanäle, die gemessen werden (16 je Multiplexer).",
        )
        "measurement.protective_earth" -> tr(
            "1: switch the protective earth relay on for each measurement. 0: off.",
            "1: Schutzleiter-Relais bei jeder Messung einschalten. 0: aus.",
        )

        "control.url" -> tr(
            "Address of the server that receives every measurement. {project_id} is replaced by the project number. Empty: nothing is sent.",
            "Adresse des Servers, der jede Messung bekommt. {project_id} wird durch die Projektnummer ersetzt. Leer: es wird nichts gesendet.",
        )
        "control.token" -> tr(
            "Access key for the server (sent as \"Authorization: Token …\").",
            "Zugangsschlüssel für den Server (wird als \"Authorization: Token …\" gesendet).",
        )
        "control.poll_sec" -> tr(
            "How often the device asks the server for commands (e.g. new settings or an update). Never: no commands.",
            "Wie oft das Gerät beim Server nach Befehlen fragt (z. B. neue Einstellungen oder ein Update). Nie: keine Befehle.",
        )
        "control.rpi" -> tr(
            "A Raspberry Pi on site collects the measurements instead of the server. true: always, false: never, not set: detected automatically.",
            "Ein Raspberry Pi vor Ort holt die Messungen statt des Servers ab. true: immer, false: nie, nicht gesetzt: wird automatisch erkannt.",
        )

        "portal.ssid" -> tr("Name of the setup network. Default: Setup-<device hash>.", "Name des Einrichtungsnetzes. Standard: Setup-<Device-Hash>.")
        "portal.pwd" -> tr(
            "Password of the setup network, at least 8 characters. Empty: open network.",
            "Passwort des Einrichtungsnetzes, mindestens 8 Zeichen. Leer: offenes Netz.",
        )
        "portal.timeout_sec" -> tr(
            "Without any use of the setup network for this long, the device restarts and tries its Wi-Fi again. Default 600.",
            "Wird das Einrichtungsnetz so lange nicht genutzt, startet das Gerät neu und versucht es wieder mit seinem WLAN. Standard 600.",
        )

        "$ROUTER.user" -> tr("User name of the router.", "Benutzername des Routers.")
        "$ROUTER.pwd" -> tr("Password of the router.", "Passwort des Routers.")
        else -> null
    }
}
