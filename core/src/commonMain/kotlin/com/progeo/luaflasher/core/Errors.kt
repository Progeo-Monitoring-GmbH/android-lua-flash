package com.progeo.luaflasher.core

import com.progeo.luaflasher.core.io.hexUpper
import com.progeo.lang.tr

/**
 * Failures the user can act on. [userMessage] is shown as is (PLAN.md section 11);
 * [message] carries the technical detail for logs.
 */
open class FlasherException(
    val userMessage: String,
    detail: String? = null,
    cause: Throwable? = null,
) : Exception(detail ?: userMessage, cause)

// --- Phase A: ROM bootloader ---

class NoSyncException : FlasherException(
    tr(
        "The ESP does not answer. Set the boot jumper, press RST, Retry. Does the board have its own power supply?",
        "Der ESP antwortet nicht. Setz den Boot-Jumper, drück RST, dann Erneut versuchen. Hat das Board eine eigene " +
            "Stromversorgung?",
    ),
)

class WrongChipException(magic: Long) : FlasherException(
    tr("Connected chip is not an ESP8266.", "Der angeschlossene Chip ist kein ESP8266."),
    "Chip detect register returned 0x${magic.hexUpper(8)}",
)

class RomTimeoutException(op: Int) : FlasherException(
    tr(
        "The ESP stopped answering. Check the cable and the power supply, press RST (jumper set) and retry.",
        "Der ESP antwortet nicht mehr. Prüf Kabel und Stromversorgung, drück RST (Jumper gesetzt) und versuch es " +
            "erneut.",
    ),
    "Timeout waiting for the response to command 0x${op.hexUpper(2)}",
)

class RomErrorException(op: Int, status: Int, error: Int) : FlasherException(
    tr(
        "The ESP bootloader reported an error (0x${error.hexUpper(2)}). Press RST (jumper set) and retry.",
        "Der ESP-Bootloader meldet einen Fehler (0x${error.hexUpper(2)}). Drück RST (Jumper gesetzt) und versuch es erneut.",
    ),
    "Command 0x${op.hexUpper(2)} failed: status $status error 0x${error.hexUpper(2)}",
)

class FlashWriteException(address: Long, cause: Throwable?) : FlasherException(
    tr(
        "Writing failed at 0x${address.hexUpper(5)}. Press RST (jumper set) and retry; the board stays recoverable.",
        "Schreiben bei 0x${address.hexUpper(5)} fehlgeschlagen. Drück RST (Jumper gesetzt) und versuch es erneut; das Board bleibt " +
            "wiederherstellbar.",
    ),
    "Writing failed at 0x${address.hexUpper(5)}: ${cause?.message}",
    cause,
)

// --- Phase B: NodeMCU console ---

class NoPromptException : FlasherException(
    tr(
        "No answer from NodeMCU. Remove the jumper, press RST. Check the power supply.",
        "Keine Antwort von NodeMCU. Entfern den Jumper, drück RST. Prüf die Stromversorgung.",
    ),
)

class LuaCommandException(command: String, val luaError: String) : FlasherException(
    tr("The board reported an error: $luaError", "Das Board meldet einen Fehler: $luaError"),
    "Lua command failed: $command -> $luaError",
)

class LuaTimeoutException(command: String) : FlasherException(
    tr(
        "The board stopped answering. Check the cable and the power supply, then retry.",
        "Das Board antwortet nicht mehr. Prüf Kabel und Stromversorgung und versuch es dann erneut.",
    ),
    "Timeout waiting for the result of: $command",
)

class UploadException(path: String, detail: String) : FlasherException(
    tr(
        "Uploading $path failed. Retry; the install can be repeated safely.",
        "Hochladen von $path fehlgeschlagen. Versuch es erneut; die Installation kann gefahrlos wiederholt werden.",
    ),
    "Upload of $path failed: $detail",
)

class LfsReloadException(error: String) : FlasherException(
    tr(
        "The code image does not match the firmware on the board. Run Full install.",
        "Das Code-Image passt nicht zur Firmware auf dem Board. Führ die Vollinstallation aus.",
    ),
    "node.LFS.reload failed: $error",
)

class WrongFirmwareException(found: String) : FlasherException(
    tr(
        "The firmware on the board does not fit this bundle. Run Full install.",
        "Die Firmware auf dem Board passt nicht zu diesem Bundle. Führ die Vollinstallation aus.",
    ),
    "Board reports: $found",
)

class DeviceConfigException(error: String) : FlasherException(
    tr("The device config is invalid: $error", "Die Gerätekonfiguration ist ungültig: $error"),
)

// --- Bundles ---

class SignatureException(detail: String) : FlasherException(
    tr("Download is not genuine and was deleted.", "Der Download ist nicht echt und wurde gelöscht."),
    detail,
)

class BundleException(userMessage: String, detail: String? = null) : FlasherException(userMessage, detail)

class AppTooOldException(detail: String) : FlasherException(
    tr("Update the app to use this release.", "Aktualisiere die App, um dieses Release zu nutzen."),
    detail,
)
