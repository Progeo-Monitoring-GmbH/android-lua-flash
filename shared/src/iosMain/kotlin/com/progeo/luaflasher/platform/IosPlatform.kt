package com.progeo.luaflasher.platform

import com.progeo.core.security.SecretCipher
import com.progeo.luaflasher.router.IosRouterNetwork
import com.progeo.luaflasher.router.wifi.IosWifiProbes
import com.progeo.luaflasher.usb.NoSerialPorts
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid
import platform.posix.uname
import platform.posix.utsname

/**
 * What the app needs from iOS. No USB serial (iOS has no API for USB-UART adapters), no cable to
 * a router, and the Wi-Fi measurement has no radio values (iOS does not tell an app RSSI or link
 * rate); everything else works as on Android.
 */
class IosPlatform : AppPlatform {
    override val fileSystem: FileSystem = FileSystem.SYSTEM

    private val support = directory(NSApplicationSupportDirectory)

    override val filesDir: Path = support / "files"

    // Tokens and router records: kept out of iCloud and iTunes backups like Android's no-backup dir.
    override val noBackupDir: Path = support / "nobackup"

    override val cacheDir: Path = directory(NSCachesDirectory)

    init {
        for (dir in listOf(filesDir, noBackupDir, cacheDir)) fileSystem.createDirectories(dir)
        NSURL.fileURLWithPath(noBackupDir.toString())
            .setResourceValue(NSNumber(bool = true), forKey = NSURLIsExcludedFromBackupKey, error = null)
    }

    override val deviceName: String = "Apple ${machine()}"

    override fun secretCipher(alias: String) = SecretCipher(alias)

    override fun httpClient(block: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(Darwin) { block() }

    override val serialPorts = NoSerialPorts
    override val routerNetwork = IosRouterNetwork()
    override val wifiProbes = IosWifiProbes

    private val tasks = HashMap<BackgroundWork, UIBackgroundTaskIdentifier>()

    /**
     * iOS gives an app in the background only a short time (about 30 seconds) to finish. A long
     * job (router update) asks for it so that a quick switch to another app does not break it;
     * the user should keep the app open until the job is done.
     */
    override fun keepAlive(work: BackgroundWork) {
        val app = UIApplication.sharedApplication
        tasks.remove(work)?.let { app.endBackgroundTask(it) }
        var id: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid
        id = app.beginBackgroundTaskWithName("progeo.${work.name.lowercase()}") {
            if (tasks[work] == id) tasks.remove(work)
            app.endBackgroundTask(id)
        }
        if (id != UIBackgroundTaskInvalid) tasks[work] = id
    }

    private companion object {
        fun directory(kind: ULong): Path {
            val paths = NSSearchPathForDirectoriesInDomains(kind, NSUserDomainMask, true)
            return (paths.first() as String).toPath()
        }

        /** The hardware model, e.g. "iPhone15,2" (UIDevice only says "iPhone"). */
        fun machine(): String = memScoped {
            val name = alloc<utsname>()
            if (uname(name.ptr) == 0) name.machine.toKString() else "iPhone"
        }
    }
}
