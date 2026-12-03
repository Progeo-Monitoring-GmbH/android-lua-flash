package com.progeo.luaflasher.router.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.progeo.lang.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

/** One second of the measurement, for the overview of the whole run. */
data class SecondBucket(val tMs: Long, val sent: Int, val lost: Int, val rttMedianMs: Float?, val rttMaxMs: Float?, val rssiDbm: Int?)

data class WifiMeterUi(
    val running: Boolean = false,
    /** "icmp" or "tcp". */
    val method: String? = null,
    val elapsedMs: Long = 0,
    /** Every probe of the last [WifiMeter.RECENT_MS] (the detailed view). */
    val recent: List<Probe> = emptyList(),
    val recentRadio: List<RadioSample> = emptyList(),
    /** The whole run in seconds. */
    val overview: List<SecondBucket> = emptyList(),
    val current: RadioSample? = null,
    val stats: WifiStats? = null,
    val points: List<MeasurePoint> = emptyList(),
    val pointStats: List<WifiStats> = emptyList(),
    val error: String? = null,
    /** The last finished measurement (goes with the report). */
    val recording: WifiRecording? = null,
)

/**
 * Measures the router's Wi-Fi from the phone while it runs: a ping to the router every
 * [INTERVAL_MS] (each answer kept, for a high time resolution of delay, jitter and losses) and
 * Android's RSSI, link speed and frequency as often as Android updates them (every few seconds).
 */
class WifiMeter(context: Context, private val scope: CoroutineScope) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wm = context.applicationContext.getSystemService(WifiManager::class.java)

    private val _state = MutableStateFlow(WifiMeterUi())
    val state: StateFlow<WifiMeterUi> = _state.asStateFlow()

    private val lock = Any()
    private var job: Job? = null

    /** Set before the loops start and cleared by [stop]; the loops check it (the ping loop blocks, so cancelling alone does not end it). */
    @Volatile
    private var active = false
    private var serial: String? = null
    private var ssid: String? = null
    private var started: String = ""
    private var method = "icmp"
    private var t0 = 0L
    private val probes = ArrayList<Probe>()
    private val radio = ArrayList<RadioSample>()
    private val points = ArrayList<MeasurePoint>()
    private val overview = ArrayList<SecondBucket>()

    val running: Boolean get() = active

    /** The finished measurement of [serial], if any. */
    fun recordingOf(serial: String): WifiRecording? = _state.value.recording?.takeIf { it.serial == serial }

    /** Starts a new measurement of the router at [host] through [network]; a running one is stopped first. */
    fun start(serial: String, network: Network, host: String, ssid: String?) {
        stop()
        synchronized(lock) {
            this.serial = serial
            this.ssid = ssid
            probes.clear(); radio.clear(); points.clear(); overview.clear()
            started = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()
            t0 = System.nanoTime()
        }
        _state.value = WifiMeterUi(running = true, recording = _state.value.recording)
        active = true
        job = scope.launch(Dispatchers.IO) {
            val address = runCatching { InetAddress.getByName(host) }.getOrNull()
            if (address == null) {
                active = false
                _state.update { it.copy(running = false, error = tr("Router address unknown.", "Adresse des Routers unbekannt.")) }
                return@launch
            }
            launch { sampleRadio(network) }
            launch { publishLoop() }
            val icmp = IcmpPinger.open(network, address)
            method = if (icmp != null) "icmp" else "tcp"
            _state.update { it.copy(method = method) }
            if (icmp != null) icmp.use { pingLoop(it) } else tcpLoop(TcpPinger(network, address))
        }
    }

    /** Stops the measurement and keeps it as [WifiMeterUi.recording]. */
    fun stop() {
        val j = job ?: return
        job = null
        active = false
        j.cancel()
        val recording = synchronized(lock) {
            // The pings of the last second were still waiting for answers: the measurement ends
            // with the last ping that has a result.
            val end = probes.lastOrNull()?.let { it.tMs + INTERVAL_MS } ?: elapsed()
            closeOpenPoint(end)
            WifiRecording(
                serial = serial.orEmpty(), started = started, ssid = ssid, method = method,
                intervalMs = INTERVAL_MS.toInt(), timeoutMs = TIMEOUT_MS.toInt(), durationMs = end,
                probes = probes.toList(), radio = radio.filter { it.tMs < end },
                points = points.filter { it.startMs < end }.map { if (it.endMs!! > end) it.copy(endMs = end) else it },
            )
        }
        publish()
        _state.update { it.copy(running = false, recording = recording.takeIf { r -> r.probes.isNotEmpty() || r.radio.isNotEmpty() } ?: it.recording) }
    }

    /** Ends the open measuring point (if any) and starts one named [label] now. */
    fun startPoint(label: String) {
        synchronized(lock) {
            val now = elapsed()
            closeOpenPoint(now)
            points += MeasurePoint(label.trim().ifEmpty { tr("Point ${points.size + 1}", "Punkt ${points.size + 1}") }, now, null)
        }
        publish()
    }

    /** Ends the open measuring point. */
    fun endPoint() {
        synchronized(lock) { closeOpenPoint(elapsed()) }
        publish()
    }

    /** Forgets the finished measurement (after the report took it, or to discard it). */
    fun discard() = _state.update { it.copy(recording = null) }

    private fun closeOpenPoint(now: Long) {
        val i = points.indexOfLast { it.endMs == null }
        if (i >= 0) points[i] = points[i].copy(endMs = now)
    }

    private fun elapsed(): Long = (System.nanoTime() - t0) / 1_000_000

    private class Pending(val seq: Int, val tMs: Long, val sentNanos: Long) {
        var rtt: Float? = null
        var answered = false
    }

    private fun pingLoop(pinger: IcmpPinger) {
        val waiting = ArrayDeque<Pending>()
        val bySeq = HashMap<Int, Pending>()
        var seq = 0
        var next = System.nanoTime()
        while (active) {
            val p = Pending(seq, elapsed(), System.nanoTime())
            waiting.addLast(p)
            bySeq[seq] = p
            pinger.send(seq)
            seq = (seq + 1) and 0xFFFF
            next += INTERVAL_MS * 1_000_000
            pinger.receive(next) { s, rtt ->
                bySeq.remove(s)?.let { it.rtt = rtt; it.answered = true }
            }
            // Hand over in sending order: answered ones, and unanswered ones once they timed out.
            val now = System.nanoTime()
            while (waiting.isNotEmpty()) {
                val head = waiting.first()
                val timedOut = now - head.sentNanos > TIMEOUT_MS * 1_000_000
                if (!head.answered && !timedOut) break
                waiting.removeFirst()
                if (!head.answered) {
                    bySeq.remove(head.seq)
                    pinger.forget(head.seq)
                }
                add(Probe(head.tMs, head.rtt))
            }
            // Fell behind (the phone was busy): continue from now instead of sending a burst.
            if (now - next > INTERVAL_MS * 1_000_000) next = now
        }
    }

    private suspend fun tcpLoop(pinger: TcpPinger) {
        while (active) {
            val start = System.nanoTime()
            val t = elapsed()
            add(Probe(t, pinger.probe(TIMEOUT_MS.toInt())))
            val spent = (System.nanoTime() - start) / 1_000_000
            delay((INTERVAL_MS - spent).coerceAtLeast(0))
        }
    }

    private fun add(probe: Probe) = synchronized(lock) { probes += probe }

    private suspend fun sampleRadio(network: Network) {
        while (active) {
            val sample = readRadio(network, elapsed())
            synchronized(lock) { radio += sample }
            _state.update { it.copy(current = sample) }
            delay(RADIO_MS)
        }
    }

    @Suppress("DEPRECATION")
    private fun readRadio(network: Network, tMs: Long): RadioSample {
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

    private suspend fun publishLoop() {
        var lastStats = 0L
        while (active) {
            delay(PUBLISH_MS)
            val now = System.nanoTime()
            val withStats = now - lastStats > 1_000_000_000L
            if (withStats) lastStats = now
            publish(withStats)
        }
    }

    /** Pushes the current values to [state]; with [withStats] also the figures over the whole run. */
    private fun publish(withStats: Boolean = true) {
        val snapshot = synchronized(lock) {
            val end = elapsed()
            val from = end - RECENT_MS
            val recent = probes.subList(firstIndexFrom(probes, from) { it.tMs }, probes.size).toList()
            val recentRadio = radio.subList(firstIndexFrom(radio, from) { it.tMs }, radio.size).toList()
            if (withStats) extendOverview(end)
            Snapshot(end, recent, recentRadio, overview.toList(), points.toList(),
                if (withStats) WifiStats.of(probes, radio) else null,
                if (withStats) points.map { p -> statsOf(p) } else null)
        }
        _state.update {
            it.copy(
                elapsedMs = snapshot.elapsed,
                recent = snapshot.recent,
                recentRadio = snapshot.recentRadio,
                overview = snapshot.overview,
                points = snapshot.points,
                stats = snapshot.stats ?: it.stats,
                pointStats = snapshot.pointStats ?: it.pointStats,
            )
        }
    }

    private class Snapshot(
        val elapsed: Long, val recent: List<Probe>, val recentRadio: List<RadioSample>, val overview: List<SecondBucket>,
        val points: List<MeasurePoint>, val stats: WifiStats?, val pointStats: List<WifiStats>?,
    )

    private fun statsOf(p: MeasurePoint): WifiStats {
        val end = p.endMs ?: Long.MAX_VALUE
        return WifiStats.of(
            probes.subList(firstIndexFrom(probes, p.startMs) { it.tMs }, firstIndexFrom(probes, end) { it.tMs }),
            radio.subList(firstIndexFrom(radio, p.startMs) { it.tMs }, firstIndexFrom(radio, end) { it.tMs }),
        )
    }

    /** Adds the finished seconds to [overview] (a second is finished once its probes timed out at the latest). */
    private fun extendOverview(end: Long) {
        val done = (end - TIMEOUT_MS) / 1000
        var second = overview.size.toLong()
        while (second < done) {
            val from = second * 1000
            val ps = probes.subList(firstIndexFrom(probes, from) { it.tMs }, firstIndexFrom(probes, from + 1000) { it.tMs })
            val rs = radio.subList(firstIndexFrom(radio, from) { it.tMs }, firstIndexFrom(radio, from + 1000) { it.tMs })
            val rtts = ps.mapNotNull { it.rttMs }.sorted()
            overview += SecondBucket(
                tMs = from, sent = ps.size, lost = ps.count { it.rttMs == null },
                rttMedianMs = rtts.percentile(0.5), rttMaxMs = rtts.lastOrNull(),
                rssiDbm = rs.mapNotNull { it.rssiDbm }.lastOrNull(),
            )
            second++
        }
    }

    companion object {
        const val INTERVAL_MS = 100L
        const val TIMEOUT_MS = 1000L
        const val RADIO_MS = 500L
        const val PUBLISH_MS = 100L
        /** The detailed view: every probe of the last five minutes. */
        const val RECENT_MS = 5 * 60_000L

        /** First index whose [key] is >= [value] in a list sorted by [key]. */
        internal fun <T> firstIndexFrom(list: List<T>, value: Long, key: (T) -> Long): Int {
            var lo = 0
            var hi = list.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (key(list[mid]) < value) lo = mid + 1 else hi = mid
            }
            return lo
        }
    }
}
