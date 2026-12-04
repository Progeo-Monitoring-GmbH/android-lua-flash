package com.progeo.luaflasher.router.wifi

import com.progeo.lang.tr
import com.progeo.luaflasher.platform.SpinLock
import com.progeo.luaflasher.platform.monotonicNanos
import com.progeo.luaflasher.platform.nowIso
import com.progeo.luaflasher.router.RouterLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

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
 * the phone's RSSI, link speed and frequency as often as the system updates them (every few
 * seconds; iOS tells none of them). The pings and radio values come from [probes].
 */
class WifiMeter(private val probes: WifiProbes, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(WifiMeterUi())
    val state: StateFlow<WifiMeterUi> = _state.asStateFlow()

    private val lock = SpinLock()
    private var job: Job? = null

    /** Set before the loops start and cleared by [stop]; the loops check it (the ping loop blocks, so cancelling alone does not end it). */
    @Volatile
    private var active = false
    private var serial: String? = null
    private var ssid: String? = null
    private var started: String = ""
    private var method = "icmp"
    private var t0 = 0L
    private val probeList = ArrayList<Probe>()
    private val radio = ArrayList<RadioSample>()
    private val points = ArrayList<MeasurePoint>()
    private val overview = ArrayList<SecondBucket>()

    val running: Boolean get() = active

    /** The finished measurement of [serial], if any. */
    fun recordingOf(serial: String): WifiRecording? = _state.value.recording?.takeIf { it.serial == serial }

    /** Starts a new measurement of the router at [host] through [link]; a running one is stopped first. */
    fun start(serial: String, link: RouterLink, host: String, ssid: String?) {
        stop()
        lock.withLock {
            this.serial = serial
            this.ssid = ssid
            probeList.clear(); radio.clear(); points.clear(); overview.clear()
            started = nowIso()
            t0 = monotonicNanos()
        }
        _state.value = WifiMeterUi(running = true, recording = _state.value.recording)
        active = true
        job = scope.launch(Dispatchers.IO) {
            val pinger = runCatching { probes.pinger(link, host) }.getOrNull()
            if (pinger == null) {
                active = false
                _state.update { it.copy(running = false, error = tr("Router address unknown.", "Adresse des Routers unbekannt.")) }
                return@launch
            }
            launch { sampleRadio(link) }
            launch { publishLoop() }
            method = pinger.method
            _state.update { it.copy(method = method) }
            when (pinger) {
                is EchoPinger -> try {
                    pingLoop(pinger)
                } finally {
                    pinger.close()
                }
                is ConnectPinger -> tcpLoop(pinger)
            }
        }
    }

    /** Stops the measurement and keeps it as [WifiMeterUi.recording]. */
    fun stop() {
        val j = job ?: return
        job = null
        active = false
        j.cancel()
        val recording = lock.withLock {
            // The pings of the last second were still waiting for answers: the measurement ends
            // with the last ping that has a result.
            val end = probeList.lastOrNull()?.let { it.tMs + INTERVAL_MS } ?: elapsed()
            closeOpenPoint(end)
            WifiRecording(
                serial = serial.orEmpty(), started = started, ssid = ssid, method = method,
                intervalMs = INTERVAL_MS.toInt(), timeoutMs = TIMEOUT_MS.toInt(), durationMs = end,
                probes = probeList.toList(), radio = radio.filter { it.tMs < end },
                points = points.filter { it.startMs < end }.map { if (it.endMs!! > end) it.copy(endMs = end) else it },
            )
        }
        publish()
        _state.update { it.copy(running = false, recording = recording.takeIf { r -> r.probes.isNotEmpty() || r.radio.isNotEmpty() } ?: it.recording) }
    }

    /** Ends the open measuring point (if any) and starts one named [label] now. */
    fun startPoint(label: String) {
        lock.withLock {
            val now = elapsed()
            closeOpenPoint(now)
            points += MeasurePoint(label.trim().ifEmpty { tr("Point ${points.size + 1}", "Punkt ${points.size + 1}") }, now, null)
        }
        publish()
    }

    /** Ends the open measuring point. */
    fun endPoint() {
        lock.withLock { closeOpenPoint(elapsed()) }
        publish()
    }

    /** Forgets the finished measurement (after the report took it, or to discard it). */
    fun discard() = _state.update { it.copy(recording = null) }

    private fun closeOpenPoint(now: Long) {
        val i = points.indexOfLast { it.endMs == null }
        if (i >= 0) points[i] = points[i].copy(endMs = now)
    }

    private fun elapsed(): Long = (monotonicNanos() - t0) / 1_000_000

    private class Pending(val seq: Int, val tMs: Long, val sentNanos: Long) {
        var rtt: Float? = null
        var answered = false
    }

    private fun pingLoop(pinger: EchoPinger) {
        val waiting = ArrayDeque<Pending>()
        val bySeq = HashMap<Int, Pending>()
        var seq = 0
        var next = monotonicNanos()
        while (active) {
            val p = Pending(seq, elapsed(), monotonicNanos())
            waiting.addLast(p)
            bySeq[seq] = p
            pinger.send(seq)
            seq = (seq + 1) and 0xFFFF
            next += INTERVAL_MS * 1_000_000
            pinger.receive((next - monotonicNanos()).coerceAtLeast(0)) { s, rtt ->
                bySeq.remove(s)?.let { it.rtt = rtt; it.answered = true }
            }
            // Hand over in sending order: answered ones, and unanswered ones once they timed out.
            val now = monotonicNanos()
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

    private suspend fun tcpLoop(pinger: ConnectPinger) {
        while (active) {
            val start = monotonicNanos()
            val t = elapsed()
            add(Probe(t, pinger.probe(TIMEOUT_MS.toInt())))
            val spent = (monotonicNanos() - start) / 1_000_000
            delay((INTERVAL_MS - spent).coerceAtLeast(0))
        }
    }

    private fun add(probe: Probe) = lock.withLock { probeList += probe }

    private suspend fun sampleRadio(link: RouterLink) {
        while (active) {
            val sample = probes.radio(link, elapsed())
            lock.withLock { radio += sample }
            _state.update { it.copy(current = sample) }
            delay(RADIO_MS)
        }
    }

    private suspend fun publishLoop() {
        var lastStats = 0L
        while (active) {
            delay(PUBLISH_MS)
            val now = monotonicNanos()
            val withStats = now - lastStats > 1_000_000_000L
            if (withStats) lastStats = now
            publish(withStats)
        }
    }

    /** Pushes the current values to [state]; with [withStats] also the figures over the whole run. */
    private fun publish(withStats: Boolean = true) {
        val snapshot = lock.withLock {
            val end = elapsed()
            val from = end - RECENT_MS
            val recent = probeList.subList(firstIndexFrom(probeList, from) { it.tMs }, probeList.size).toList()
            val recentRadio = radio.subList(firstIndexFrom(radio, from) { it.tMs }, radio.size).toList()
            if (withStats) extendOverview(end)
            Snapshot(end, recent, recentRadio, overview.toList(), points.toList(),
                if (withStats) WifiStats.of(probeList, radio) else null,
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
            probeList.subList(firstIndexFrom(probeList, p.startMs) { it.tMs }, firstIndexFrom(probeList, end) { it.tMs }),
            radio.subList(firstIndexFrom(radio, p.startMs) { it.tMs }, firstIndexFrom(radio, end) { it.tMs }),
        )
    }

    /** Adds the finished seconds to [overview] (a second is finished once its probes timed out at the latest). */
    private fun extendOverview(end: Long) {
        val done = (end - TIMEOUT_MS) / 1000
        var second = overview.size.toLong()
        while (second < done) {
            val from = second * 1000
            val ps = probeList.subList(firstIndexFrom(probeList, from) { it.tMs }, firstIndexFrom(probeList, from + 1000) { it.tMs })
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
