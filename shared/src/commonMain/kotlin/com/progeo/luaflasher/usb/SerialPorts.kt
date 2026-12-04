package com.progeo.luaflasher.usb

import com.progeo.lang.tr
import com.progeo.luaflasher.core.FlasherException
import com.progeo.luaflasher.core.io.SerialPort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NoUsbDeviceException : FlasherException(
    tr(
        "No USB serial adapter found. Use an OTG adapter and a data cable.",
        "Kein USB-Seriell-Adapter gefunden. Nutze einen OTG-Adapter und ein Datenkabel.",
    ),
)

class UsbPermissionDeniedException : FlasherException(
    tr(
        "USB access was denied. Unplug, plug in again, allow access.",
        "Der USB-Zugriff wurde verweigert. Abstecken, wieder einstecken, Zugriff erlauben.",
    ),
)

class UsbOpenException(detail: String) : FlasherException(
    tr(
        "The USB adapter could not be opened. Unplug it, plug it in again and retry.",
        "Der USB-Adapter konnte nicht geöffnet werden. Steck ihn ab, wieder ein und versuch es erneut.",
    ),
    detail,
)

/** The platform cannot talk to USB serial adapters (iPhone: no USB host for serial chips). */
class SerialUnsupportedException : FlasherException(
    tr(
        "This device cannot flash: it has no access to USB serial adapters. Use the Android app.",
        "Dieses Gerät kann nicht flashen: Es hat keinen Zugriff auf USB-Seriell-Adapter. Nutze die Android-App.",
    ),
)

/** A USB-UART adapter the app can use. */
interface SerialDevice {
    /** Stable while the adapter is plugged in. */
    val id: String

    /** Chip and USB IDs, e.g. "CP210x (10C4:EA60)". */
    val label: String
}

/** An open port; [close] releases the adapter. */
interface SerialConnection : SerialPort {
    /** Still usable: not closed and no transfer failed. */
    val isOpen: Boolean

    fun close()
}

/** Finds adapters, asks for permission and opens ports (PLAN.md section 4, step 4). */
interface SerialPorts {
    /** False where the platform has no USB serial at all (iOS). */
    val supported: Boolean

    /** Currently attached adapters; refreshed on attach/detach. */
    val devices: StateFlow<List<SerialDevice>>

    fun refresh()

    /** The first adapter, or [NoUsbDeviceException] ([SerialUnsupportedException] where there is no USB serial). */
    fun firstDevice(): SerialDevice

    fun hasPermission(device: SerialDevice): Boolean

    /** Asks the user for access; throws [UsbPermissionDeniedException] if refused. */
    suspend fun requestPermission(device: SerialDevice)

    fun open(device: SerialDevice, baud: Int = 115200): SerialConnection
}

/** No USB serial on this platform. */
object NoSerialPorts : SerialPorts {
    override val supported = false
    private val none = MutableStateFlow<List<SerialDevice>>(emptyList())
    override val devices: StateFlow<List<SerialDevice>> = none.asStateFlow()
    override fun refresh() = Unit
    override fun firstDevice(): SerialDevice = throw SerialUnsupportedException()
    override fun hasPermission(device: SerialDevice) = false
    override suspend fun requestPermission(device: SerialDevice) = throw SerialUnsupportedException()
    override fun open(device: SerialDevice, baud: Int): SerialConnection = throw SerialUnsupportedException()
}
