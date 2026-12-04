package com.progeo.luaflasher.router.wifi

import com.progeo.lang.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** One ping to the router: sent at [tMs] (since the start), answered after [rttMs], or lost (null). */
data class Probe(val tMs: Long, val rttMs: Float?)

/** What Android reports about the phone's Wi-Fi link at [tMs]; null where it reports nothing. */
data class RadioSample(val tMs: Long, val rssiDbm: Int?, val linkMbps: Int?, val frequencyMhz: Int?)

/** A named measuring point ("Basement, sensor 3"): the samples from [startMs] up to [endMs] (null: still running). */
data class MeasurePoint(val label: String, val startMs: Long, val endMs: Long?)

/** The rating of a Wi-Fi measurement (wire names: excellent, good, fair, poor, none). */
enum class WifiRating(val wire: String, private val en: String, private val de: String) {
    EXCELLENT("excellent", "Excellent", "Sehr gut"),
    GOOD("good", "Good", "Gut"),
    FAIR("fair", "Fair", "Mittel"),
    POOR("poor", "Poor", "Schwach"),
    NONE("none", "No values", "Keine Werte"),
    ;

    val label: String get() = tr(en, de)

    companion object {
        /**
         * RSSI: -60 dBm and better excellent, -67 good, -75 fair, below poor. Losses cap it: over 1 %
         * at most fair, over 5 % poor. Without RSSI (Android gave none) only the losses count.
         */
        fun of(rssiMedian: Int?, sent: Int, lossPct: Double): WifiRating {
            if (sent == 0 && rssiMedian == null) return NONE
            var rating = when {
                rssiMedian == null -> GOOD
                rssiMedian >= -60 -> EXCELLENT
                rssiMedian >= -67 -> GOOD
                rssiMedian >= -75 -> FAIR
                else -> POOR
            }
            if (sent > 0 && lossPct > 5.0) rating = POOR
            else if (sent > 0 && lossPct > 1.0 && rating.ordinal < FAIR.ordinal) rating = FAIR
            return rating
        }
    }
}

/** Key figures of a stretch of a measurement. */
data class WifiStats(
    val sent: Int,
    val lost: Int,
    val rttMedianMs: Float?,
    val rttP95Ms: Float?,
    val rttMaxMs: Float?,
    /** Mean difference between consecutive answers. */
    val jitterMs: Float?,
    val rssiMedianDbm: Int?,
    val rssiMinDbm: Int?,
    val rssiMaxDbm: Int?,
    val linkMedianMbps: Int?,
) {
    val lossPct: Double get() = if (sent == 0) 0.0 else lost * 100.0 / sent
    val rating: WifiRating get() = WifiRating.of(rssiMedianDbm, sent, lossPct)

    fun toJson(): JsonObject = buildJsonObject {
        put("sent", sent)
        put("lost", lost)
        put("loss_pct", round2(lossPct))
        put("rtt_median_ms", rttMedianMs?.let { round2(it.toDouble()) })
        put("rtt_p95_ms", rttP95Ms?.let { round2(it.toDouble()) })
        put("rtt_max_ms", rttMaxMs?.let { round2(it.toDouble()) })
        put("jitter_ms", jitterMs?.let { round2(it.toDouble()) })
        put("rssi_median_dbm", rssiMedianDbm)
        put("rssi_min_dbm", rssiMinDbm)
        put("rssi_max_dbm", rssiMaxDbm)
        put("link_median_mbps", linkMedianMbps)
        put("rating", rating.wire)
    }

    companion object {
        fun of(probes: List<Probe>, radio: List<RadioSample>): WifiStats {
            val rtts = probes.mapNotNull { it.rttMs }
            val sorted = rtts.sorted()
            var jitterSum = 0f
            for (i in 1 until rtts.size) jitterSum += abs(rtts[i] - rtts[i - 1])
            val rssi = radio.mapNotNull { it.rssiDbm }.sorted()
            val link = radio.mapNotNull { it.linkMbps }.sorted()
            return WifiStats(
                sent = probes.size,
                lost = probes.count { it.rttMs == null },
                rttMedianMs = sorted.percentile(0.5),
                rttP95Ms = sorted.percentile(0.95),
                rttMaxMs = sorted.lastOrNull(),
                jitterMs = if (rtts.size >= 2) jitterSum / (rtts.size - 1) else null,
                rssiMedianDbm = rssi.percentile(0.5),
                rssiMinDbm = rssi.firstOrNull(),
                rssiMaxDbm = rssi.lastOrNull(),
                linkMedianMbps = link.percentile(0.5),
            )
        }
    }
}

/** The value at fraction [p] of a sorted list (nearest rank); null when empty. */
internal fun <T> List<T>.percentile(p: Double): T? =
    if (isEmpty()) null else this[(ceil(p * size).toInt() - 1).coerceIn(0, size - 1)]

private fun round2(v: Double): Double = (v * 100).roundToInt() / 100.0

/**
 * A finished (or running) Wi-Fi measurement of a router's network, as the phone saw it: pings every
 * [intervalMs] and Android's link values. [toJson] is the report's `wifi_measurement` (backend
 * docs/lua_flasher.md 3.4).
 */
data class WifiRecording(
    val serial: String,
    /** ISO time of the start. */
    val started: String,
    val ssid: String?,
    /** "icmp" or "tcp" (when the phone does not allow ping sockets). */
    val method: String,
    val intervalMs: Int,
    val timeoutMs: Int,
    val durationMs: Long,
    val probes: List<Probe>,
    val radio: List<RadioSample>,
    val points: List<MeasurePoint>,
) {
    val stats: WifiStats get() = WifiStats.of(probes, radio)

    fun stats(point: MeasurePoint): WifiStats {
        val end = point.endMs ?: Long.MAX_VALUE
        return WifiStats.of(
            probes.filter { it.tMs >= point.startMs && it.tMs < end },
            radio.filter { it.tMs >= point.startMs && it.tMs < end },
        )
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("version", 1)
        put("started", started)
        put("duration_s", (durationMs / 100) / 10.0)
        put("ssid", ssid)
        put("frequency_mhz", radio.mapNotNull { it.frequencyMhz }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key)
        put("probe", buildJsonObject {
            put("method", method)
            put("interval_ms", intervalMs)
            put("timeout_ms", timeoutMs)
        })
        put("summary", stats.toJson())
        put("points", buildJsonArray {
            points.forEach { p ->
                add(buildJsonObject {
                    put("label", p.label)
                    put("start_s", p.startMs / 1000.0)
                    put("end_s", (p.endMs ?: durationMs) / 1000.0)
                    put("summary", stats(p).toJson())
                })
            }
        })
        put("series", series())
    }

    /** Per-bucket values for the report: 1 s buckets, wider for measurements over an hour (at most [MAX_BUCKETS]). */
    fun series(): JsonObject {
        val bucketMs = max(1000L, ceil(durationMs.toDouble() / MAX_BUCKETS / 1000.0).toLong() * 1000L)
        val count = max(1, ceil(durationMs.toDouble() / bucketMs).toInt())
        val byProbe = probes.groupBy { (it.tMs / bucketMs).toInt().coerceAtMost(count - 1) }
        val byRadio = radio.groupBy { (it.tMs / bucketMs).toInt().coerceAtMost(count - 1) }
        val t = ArrayList<JsonPrimitive>(count)
        val sent = ArrayList<JsonPrimitive>(count)
        val lost = ArrayList<JsonPrimitive>(count)
        val median = ArrayList<JsonPrimitive>(count)
        val maxRtt = ArrayList<JsonPrimitive>(count)
        val rssi = ArrayList<JsonPrimitive>(count)
        val link = ArrayList<JsonPrimitive>(count)
        for (i in 0 until count) {
            val ps = byProbe[i].orEmpty()
            val rtts = ps.mapNotNull { it.rttMs }.sorted()
            val rs = byRadio[i].orEmpty()
            t += JsonPrimitive(i * bucketMs / 1000.0)
            sent += JsonPrimitive(ps.size)
            lost += JsonPrimitive(ps.count { it.rttMs == null })
            median += rtts.percentile(0.5)?.let { JsonPrimitive(round2(it.toDouble())) } ?: JsonNull
            maxRtt += rtts.lastOrNull()?.let { JsonPrimitive(round2(it.toDouble())) } ?: JsonNull
            rssi += rs.mapNotNull { it.rssiDbm }.sorted().percentile(0.5)?.let(::JsonPrimitive) ?: JsonNull
            link += rs.mapNotNull { it.linkMbps }.sorted().percentile(0.5)?.let(::JsonPrimitive) ?: JsonNull
        }
        return buildJsonObject {
            put("bucket_s", bucketMs / 1000.0)
            put("t_s", JsonArray(t))
            put("sent", JsonArray(sent))
            put("lost", JsonArray(lost))
            put("rtt_median_ms", JsonArray(median))
            put("rtt_max_ms", JsonArray(maxRtt))
            put("rssi_dbm", JsonArray(rssi))
            put("link_mbps", JsonArray(link))
        }
    }

    companion object {
        const val MAX_BUCKETS = 3600
    }
}
