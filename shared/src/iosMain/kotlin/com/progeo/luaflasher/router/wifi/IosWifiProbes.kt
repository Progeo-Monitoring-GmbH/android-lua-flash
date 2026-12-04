package com.progeo.luaflasher.router.wifi

import com.progeo.luaflasher.platform.monotonicNanos
import com.progeo.luaflasher.router.RouterLink
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.EINPROGRESS
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.O_NONBLOCK
import platform.posix.POLLOUT
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.close
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getsockopt
import platform.darwin.inet_pton
import platform.posix.in_addr
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import kotlinx.cinterop.IntVar

/**
 * The Wi-Fi measurement on iOS: TCP connects to the router's web port (an app cannot send ICMP
 * echo there without extra work, and the connect time shows the same losses and delays). iOS
 * tells an app neither RSSI nor link rate, so the radio values stay empty.
 */
object IosWifiProbes : WifiProbes {
    override fun pinger(link: RouterLink, host: String): Pinger? {
        val address = memScoped {
            val a = alloc<in_addr>()
            if (inet_pton(AF_INET, host, a.ptr) == 1) a.s_addr else null
        } ?: return null
        return PosixTcpPinger(address)
    }

    override fun radio(link: RouterLink, tMs: Long) = RadioSample(tMs, null, null, null)
}

/** A non-blocking connect to [address] (network byte order) on [port], timed. */
private class PosixTcpPinger(private val address: UInt, private val port: Int = 443) : ConnectPinger {
    override fun probe(timeoutMs: Int): Float? = memScoped {
        val fd = socket(AF_INET, SOCK_STREAM, 0)
        if (fd < 0) return null
        try {
            fcntl(fd, F_SETFL, fcntl(fd, F_GETFL, 0) or O_NONBLOCK)
            val sa = alloc<sockaddr_in>()
            sa.sin_len = sizeOf<sockaddr_in>().convert()
            sa.sin_family = AF_INET.convert()
            // Network byte order (big endian) on a little-endian CPU.
            sa.sin_port = (((port and 0xff) shl 8) or ((port shr 8) and 0xff)).convert()
            sa.sin_addr.s_addr = address
            val start = monotonicNanos()
            val r = connect(fd, sa.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
            if (r != 0) {
                if (errno != EINPROGRESS) return null
                val p = alloc<pollfd>()
                p.fd = fd
                p.events = POLLOUT.convert()
                if (poll(p.ptr, 1u, timeoutMs) <= 0) return null
                val err = alloc<IntVar>()
                val len = alloc<socklen_tVar>()
                len.value = sizeOf<IntVar>().convert()
                if (getsockopt(fd, SOL_SOCKET, SO_ERROR, err.ptr, len.ptr) != 0 || err.value != 0) return null
            }
            (monotonicNanos() - start) / 1_000_000f
        } finally {
            close(fd)
        }
    }
}
