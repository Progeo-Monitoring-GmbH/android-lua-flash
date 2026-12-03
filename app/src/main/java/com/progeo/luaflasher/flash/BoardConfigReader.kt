package com.progeo.luaflasher.flash

import com.progeo.lang.tr
import com.progeo.luaflasher.core.FlasherException
import com.progeo.luaflasher.core.bundle.DEVICE_CONFIG_PATH
import com.progeo.luaflasher.core.config.LuaJson
import com.progeo.luaflasher.core.config.LuaParseException
import com.progeo.luaflasher.core.nodemcu.LuaConsole
import com.progeo.luaflasher.core.nodemcu.NodeMcuFiles
import com.progeo.luaflasher.usb.UsbSerialManager
import kotlinx.serialization.json.JsonObject

class NoDeviceConfigException : FlasherException(
    tr(
        "The board has no config/device_config.lua yet. Create a profile instead, or fetch it via the server.",
        "Das Board hat noch keine config/device_config.lua. Leg stattdessen ein Profil an oder hol sie über den " +
            "Server.",
    ),
)

class BadDeviceConfigException(detail: String) : FlasherException(
    tr(
        "The board's config/device_config.lua could not be read: $detail",
        "Die config/device_config.lua des Boards konnte nicht gelesen werden: $detail",
    ),
)

/**
 * Reads `config/device_config.lua` from the board on the USB adapter, over the NodeMCU Lua
 * console (the board runs normally: jumper removed, own power supply). No login needed.
 */
class BoardConfigReader(private val usb: UsbSerialManager, private val session: FlashSession) {

    suspend fun read(onStatus: (String) -> Unit = {}): JsonObject {
        if (session.isActive) {
            throw FlasherException(
                tr(
                    "A flash job holds the USB port. Finish or cancel it first.",
                    "Ein Flash-Auftrag belegt den USB-Port. Schließ ihn erst ab oder brich ihn ab.",
                ),
            )
        }
        if (session.portBusy()) {
            throw FlasherException(
                tr(
                    "An M5 job holds the USB port. Wait until it has finished.",
                    "Ein M5-Auftrag belegt den USB-Port. Warte, bis er fertig ist.",
                ),
            )
        }
        onStatus(tr("Connecting to the USB adapter…", "Verbinde mit dem USB-Adapter…"))
        val device = usb.firstDevice()
        usb.requestPermission(device)
        val port = usb.open(device)
        try {
            port.purge()
            val console = LuaConsole(port)
            onStatus(
                tr(
                    "Waiting for NodeMCU… (press RST on the board if this takes long)",
                    "Warte auf NodeMCU… (drück RST am Board, falls das lange dauert)",
                ),
            )
            console.waitForPrompt(PROMPT_TIMEOUT_MS)
            val files = NodeMcuFiles(console)
            val size = files.list()[DEVICE_CONFIG_PATH] ?: throw NoDeviceConfigException()
            onStatus(tr("Reading $DEVICE_CONFIG_PATH ($size bytes)…", "Lese $DEVICE_CONFIG_PATH ($size Bytes)…"))
            val bytes = files.read(DEVICE_CONFIG_PATH, size) ?: throw NoDeviceConfigException()
            return try {
                LuaJson.parse(String(bytes, Charsets.UTF_8))
            } catch (e: LuaParseException) {
                throw BadDeviceConfigException(e.message ?: tr("syntax error", "Syntaxfehler"))
            }
        } finally {
            port.close()
        }
    }

    companion object {
        private const val PROMPT_TIMEOUT_MS = 45_000L
    }
}
