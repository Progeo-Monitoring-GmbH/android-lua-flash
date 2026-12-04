package com.progeo.luaflasher.router.wifi

import com.progeo.luaflasher.router.RouterLink

/** What the Wi-Fi measurement needs from the platform: pings to the router and the radio values. */
interface WifiProbes {
    /**
     * A pinger for the router at [host] through [link]: ICMP echo where the platform allows it,
     * else TCP connects. Null if the address cannot be resolved.
     */
    fun pinger(link: RouterLink, host: String): Pinger?

    /** RSSI, link rate and frequency of [link] now (null values where the platform does not tell). */
    fun radio(link: RouterLink, tMs: Long): RadioSample
}

sealed interface Pinger {
    /** "icmp" or "tcp", for the report. */
    val method: String
}

/** ICMP echo: sends and receives independently, so many pings can be under way. */
interface EchoPinger : Pinger {
    override val method: String get() = "icmp"

    fun send(seq: Int)

    /** Waits up to [forNanos] for answers; [onReply] gets the sequence number and the round trip. */
    fun receive(forNanos: Long, onReply: (seq: Int, rttMs: Float) -> Unit)

    /** Stops waiting for [seq] (timed out). */
    fun forget(seq: Int)

    fun close()
}

/** TCP connect to the router's web port: one probe at a time. */
interface ConnectPinger : Pinger {
    override val method: String get() = "tcp"

    /** The time to connect in ms, or null after [timeoutMs] or on failure. */
    fun probe(timeoutMs: Int): Float?
}
