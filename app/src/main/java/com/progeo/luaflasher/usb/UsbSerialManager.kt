package com.progeo.luaflasher.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** A USB-UART adapter the app can use. */
data class UsbSerialDevice(val driver: UsbSerialDriver) : SerialDevice {
    val device: UsbDevice get() = driver.device
    override val id: String get() = device.deviceName
    override val label: String
        get() {
            val chip = when (device.vendorId) {
                0x10C4 -> "CP210x"
                0x1A86 -> "CH340"
                0x0403 -> "FTDI"
                0x067B -> "PL2303"
                0x303A -> "ESP32 USB"
                else -> driver.javaClass.simpleName.removeSuffix("SerialDriver")
            }
            return "$chip (%04X:%04X)".format(device.vendorId, device.productId)
        }
}

/** Finds adapters, asks for permission and opens ports (PLAN.md section 4, step 4). */
class UsbSerialManager(private val context: Context) : SerialPorts {
    override val supported = true

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    private val _devices = MutableStateFlow<List<SerialDevice>>(emptyList())

    /** Currently attached adapters; refreshed on attach/detach. */
    override val devices: StateFlow<List<SerialDevice>> = _devices.asStateFlow()

    init {
        refresh()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) = refresh()
            },
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun refresh() {
        val known = setOf(0x10C4, 0x1A86, 0x0403, 0x067B, 0x303A)
        _devices.value = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
            .map { UsbSerialDevice(it) }
            .sortedBy { if (it.device.vendorId in known) 0 else 1 }
    }

    override fun firstDevice(): SerialDevice = devices.value.firstOrNull() ?: run {
        refresh()
        devices.value.firstOrNull() ?: throw NoUsbDeviceException()
    }

    override fun hasPermission(device: SerialDevice) = usbManager.hasPermission(device.usb)

    private val SerialDevice.usb: UsbDevice get() = (this as UsbSerialDevice).device

    /** Asks the user for access; throws [UsbPermissionDeniedException] if refused. */
    override suspend fun requestPermission(device: SerialDevice) {
        if (usbManager.hasPermission(device.usb)) return
        val granted = suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    if (intent.action != ACTION_PERMISSION) return
                    runCatching { context.unregisterReceiver(this) }
                    if (cont.isActive) cont.resume(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
            val intent = Intent(ACTION_PERMISSION).setPackage(context.packageName)
            // The system fills in EXTRA_DEVICE and EXTRA_PERMISSION_GRANTED, so the intent must be mutable.
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            usbManager.requestPermission(device.usb, PendingIntent.getBroadcast(context, 0, intent, flags))
        }
        if (!granted && !usbManager.hasPermission(device.usb)) throw UsbPermissionDeniedException()
    }

    /** Opens the first port of [device] at 115200 8N1. */
    override fun open(device: SerialDevice, baud: Int): AndroidSerialPort {
        if (!usbManager.hasPermission(device.usb)) throw UsbPermissionDeniedException()
        val connection = usbManager.openDevice(device.usb) ?: throw UsbOpenException("openDevice returned null")
        val port = (device as UsbSerialDevice).driver.ports.firstOrNull() ?: throw UsbOpenException("adapter has no serial port")
        try {
            port.open(connection)
            port.setParameters(baud, 8, com.hoho.android.usbserial.driver.UsbSerialPort.STOPBITS_1, com.hoho.android.usbserial.driver.UsbSerialPort.PARITY_NONE)
            // No auto-reset on our boards; keep both lines idle so other boards are not held in reset.
            runCatching { port.dtr = false }
            runCatching { port.rts = false }
        } catch (e: Exception) {
            runCatching { port.close() }
            throw UsbOpenException(e.message ?: e.javaClass.simpleName)
        }
        return AndroidSerialPort(port)
    }

    companion object {
        private const val ACTION_PERMISSION = "com.progeo.luaflasher.USB_PERMISSION"
    }
}
