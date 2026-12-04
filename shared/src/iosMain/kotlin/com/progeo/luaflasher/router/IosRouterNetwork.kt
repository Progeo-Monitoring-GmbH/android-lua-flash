package com.progeo.luaflasher.router

import com.progeo.teltonika.tls.CertificatePin
import com.progeo.teltonika.tls.pinTo
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSError
import platform.NetworkExtension.NEHotspotConfiguration
import platform.NetworkExtension.NEHotspotConfigurationErrorAlreadyAssociated
import platform.NetworkExtension.NEHotspotConfigurationErrorDomain
import platform.NetworkExtension.NEHotspotConfigurationManager
import platform.NetworkExtension.NEHotspotNetwork
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume

private class IosRouterLink : RouterLink {
    // iOS does not tell an app the gateway: RouterController falls back to the router's LAN IP.
    override val gateway: String? = null
    override val viaCable = false
}

/**
 * Joins the router's Wi-Fi with NEHotspotConfiguration (needs the Hotspot Configuration and
 * Access Wi-Fi Information entitlements). iOS asks the user once per network. While the app is in
 * front, traffic to the router's subnet goes over that Wi-Fi; the backend keeps using the internet
 * iOS picks (mobile data when the router's Wi-Fi has none). No cable: iOS gives an app no way to
 * a USB Ethernet adapter.
 */
class IosRouterNetwork : RouterNetwork {
    @Volatile
    private var joined: String? = null

    // iOS tells an app nothing about losing the network; a failing request says it instead.
    override val lost: Boolean get() = false

    override val cableSupported = false

    override suspend fun joinWifi(ssid: String, passphrase: String?, timeoutMs: Int): RouterLink {
        val config = if (passphrase.isNullOrEmpty()) {
            NEHotspotConfiguration(sSID = ssid)
        } else {
            NEHotspotConfiguration(sSID = ssid, passphrase = passphrase, isWEP = false)
        }
        // Forgotten again when the app goes to the background: the phone does not stay on the router.
        config.joinOnce = true
        // The callback's error, wrapped: a null error is success, a null result a timeout.
        val applied = withTimeoutOrNull(timeoutMs.toLong()) {
            suspendCancellableCoroutine<Array<NSError?>> { c ->
                NEHotspotConfigurationManager.sharedManager.applyConfiguration(config) { e -> if (c.isActive) c.resume(arrayOf(e)) }
            }
        } ?: throw RouterWifiException(ssid)
        val error = applied[0]
        // Already on it is fine; refused by the user or wrong settings is not.
        val alreadyOn = error?.domain == NEHotspotConfigurationErrorDomain && error.code == NEHotspotConfigurationErrorAlreadyAssociated
        if (error != null && !alreadyOn) throw RouterWifiException(ssid)
        joined = ssid
        // applyConfiguration may report success with a wrong passphrase: wait until the phone is on it.
        val on = withTimeoutOrNull(timeoutMs.toLong()) {
            while (currentSsid() != ssid) delay(500)
            true
        }
        if (on == null) {
            release()
            throw RouterWifiException(ssid)
        }
        return IosRouterLink()
    }

    override suspend fun cable(): RouterLink = throw NoCableException()

    override fun release() {
        val ssid = joined ?: return
        joined = null
        NEHotspotConfigurationManager.sharedManager.removeConfigurationForSSID(ssid)
    }

    override fun httpClient(link: RouterLink, pin: CertificatePin): HttpClient = HttpClient(Darwin) {
        engine {
            pinTo(pin)
            configureRequest { setTimeoutInterval(30.0) }
        }
    }

    private suspend fun currentSsid(): String? = suspendCancellableCoroutine { c ->
        NEHotspotNetwork.fetchCurrentWithCompletionHandler { network -> if (c.isActive) c.resume(network?.SSID) }
    }
}
