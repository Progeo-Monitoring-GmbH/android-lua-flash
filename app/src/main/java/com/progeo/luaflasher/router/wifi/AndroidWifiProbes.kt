package com.progeo.luaflasher.router.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.progeo.luaflasher.router.AndroidRouterLink
import com.progeo.luaflasher.router.RouterLink
import java.net.InetAddress

/**
 * Pings through the router's network only, ICMP if the phone allows ping sockets, else TCP; the
 * radio values from Android's WifiInfo (updated by Android every few seconds).
 */
class AndroidWifiProbes(context: Context) : WifiProbes {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wm = context.applicationContext.getSystemService(WifiManager::class.java)

    override fun pinger(link: RouterLink, host: String): Pinger? {
        val network = (link as AndroidRouterLink).network
        val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
        return IcmpPinger.open(network, address) ?: TcpPinger(network, address)
    }

    @Suppress("DEPRECATION")
    override fun radio(link: RouterLink, tMs: Long): RadioSample {
        val network = (link as AndroidRouterLink).network
        val info: WifiInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            cm.getNetworkCapabilities(network)?.transportInfo as? WifiInfo
        } else {
            // Before Android 12 the router's Wi-Fi is the phone's only Wi-Fi connection.
            wm?.connectionInfo
        }
        return RadioSample(
            tMs = tMs,
            rssiDbm = info?.rssi?.takeIf { it in -126..-1 },
            linkMbps = info?.linkSpeed?.takeIf { it > 0 },
            frequencyMhz = info?.frequency?.takeIf { it > 0 },
        )
    }
}
