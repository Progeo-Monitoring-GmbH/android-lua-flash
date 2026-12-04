package com.progeo.luaflasher.router.wifi

import android.net.Network
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileDescriptor
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Pings the router through [network] only (the router's Wi-Fi, not the phone's internet).
 *
 * ICMP echo over an unprivileged ping socket (`SOCK_DGRAM`/`IPPROTO_ICMP`, which Android allows apps):
 * the kernel fills in identifier and checksum and hands this socket only its own replies. Probes go
 * out on a fixed clock and do not wait for each other, so a slow answer does not delay the next one.
 */
class IcmpPinger private constructor(private val fd: FileDescriptor, private val host: InetAddress) : EchoPinger {
    private val sentAt = HashMap<Int, Long>()
    private val buffer = ByteArray(1500)

    /** Sends echo request [seq] (16 bit) now. */
    override fun send(seq: Int) {
        val packet = ByteArray(16)
        packet[0] = 8 // echo request
        packet[6] = (seq shr 8).toByte()
        packet[7] = seq.toByte()
        sentAt[seq and 0xFFFF] = System.nanoTime()
        try {
            Os.sendto(fd, packet, 0, packet.size, 0, host, 0)
        } catch (e: ErrnoException) {
            // No route / network down: the probe stays unanswered and counts as lost.
        }
    }

    /**
     * Collects replies for [forNanos]: calls [onReply] with sequence number and round trip time in
     * ms for each answer to a probe still waiting.
     */
    override fun receive(forNanos: Long, onReply: (seq: Int, rttMs: Float) -> Unit) {
        val untilNanos = System.nanoTime() + forNanos
        val pfd = StructPollfd().apply {
            fd = this@IcmpPinger.fd
            events = OsConstants.POLLIN.toShort()
        }
        while (true) {
            val waitMs = ((untilNanos - System.nanoTime()) / 1_000_000).toInt()
            if (waitMs <= 0) return
            val ready = try {
                Os.poll(arrayOf(pfd), waitMs)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EINTR) continue else return
            }
            if (ready <= 0) return
            val n = try {
                Os.recvfrom(fd, buffer, 0, buffer.size, 0, null) // poll said a datagram is waiting
            } catch (e: ErrnoException) {
                continue
            }
            val now = System.nanoTime()
            // Ping sockets deliver the ICMP header without the IP header.
            if (n < 8 || buffer[0].toInt() != 0) continue
            val seq = ((buffer[6].toInt() and 0xFF) shl 8) or (buffer[7].toInt() and 0xFF)
            val sent = sentAt.remove(seq) ?: continue
            onReply(seq, (now - sent) / 1_000_000f)
        }
    }

    /** Forgets probe [seq] (it timed out); a late reply is then ignored. */
    override fun forget(seq: Int) {
        sentAt.remove(seq and 0xFFFF)
    }

    override fun close() {
        runCatching { Os.close(fd) }
    }

    companion object {
        /** Null when the phone does not allow ping sockets. */
        fun open(network: Network, host: InetAddress): IcmpPinger? = try {
            val fd = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_ICMP)
            try {
                network.bindSocket(fd)
                IcmpPinger(fd, host)
            } catch (e: Exception) {
                runCatching { Os.close(fd) }
                null
            }
        } catch (e: ErrnoException) {
            null
        }
    }
}

/**
 * Fallback without ICMP: the time a TCP connection to the router's web server takes to open (one
 * round trip). Blocks for up to [timeoutMs]; null when it failed or timed out.
 */
class TcpPinger(private val network: Network, private val host: InetAddress, private val port: Int = 443) : ConnectPinger {
    override fun probe(timeoutMs: Int): Float? {
        val socket: Socket = network.socketFactory.createSocket()
        return try {
            val start = System.nanoTime()
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            (System.nanoTime() - start) / 1_000_000f
        } catch (e: Exception) {
            null
        } finally {
            runCatching { socket.close() }
        }
    }
}
