package com.progeo.luaflasher.router

import com.progeo.luaflasher.router.wifi.MeasurePoint
import com.progeo.luaflasher.router.wifi.Probe
import com.progeo.luaflasher.router.wifi.RadioSample
import com.progeo.luaflasher.router.wifi.WifiMeter
import com.progeo.luaflasher.router.wifi.WifiRating
import com.progeo.luaflasher.router.wifi.WifiRecording
import com.progeo.luaflasher.router.wifi.WifiStats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WifiRecordingTest {

    private fun probes(vararg rtts: Float?, everyMs: Long = 100, fromMs: Long = 0) =
        rtts.mapIndexed { i, r -> Probe(fromMs + i * everyMs, r) }

    @Test
    fun `stats - median, p95, max, jitter and losses`() {
        val s = WifiStats.of(probes(2f, 4f, null, 6f, 100f), listOf(RadioSample(0, -60, 72, 2437), RadioSample(500, -70, 65, 2437)))
        assertEquals(5, s.sent)
        assertEquals(1, s.lost)
        assertEquals(20.0, s.lossPct)
        assertEquals(4f, s.rttMedianMs) // nearest rank of 2, 4, 6, 100
        assertEquals(100f, s.rttP95Ms)
        assertEquals(100f, s.rttMaxMs)
        assertEquals((2f + 2f + 94f) / 3, s.jitterMs!!, 0.001f)
        assertEquals(-70, s.rssiMedianDbm)
        assertEquals(-70, s.rssiMinDbm)
        assertEquals(-60, s.rssiMaxDbm)
        assertEquals(WifiRating.POOR, s.rating) // 20 % lost
    }

    @Test
    fun `stats - empty`() {
        val s = WifiStats.of(emptyList(), emptyList())
        assertEquals(0.0, s.lossPct)
        assertNull(s.rttMedianMs)
        assertNull(s.jitterMs)
        assertEquals(WifiRating.NONE, s.rating)
    }

    @Test
    fun `rating - RSSI thresholds, capped by losses`() {
        assertEquals(WifiRating.EXCELLENT, WifiRating.of(-60, 100, 0.0))
        assertEquals(WifiRating.GOOD, WifiRating.of(-61, 100, 0.0))
        assertEquals(WifiRating.GOOD, WifiRating.of(-67, 100, 1.0))
        assertEquals(WifiRating.FAIR, WifiRating.of(-68, 100, 0.0))
        assertEquals(WifiRating.POOR, WifiRating.of(-76, 100, 0.0))
        assertEquals(WifiRating.FAIR, WifiRating.of(-50, 100, 1.5))
        assertEquals(WifiRating.POOR, WifiRating.of(-50, 100, 6.0))
        assertEquals(WifiRating.POOR, WifiRating.of(-80, 100, 2.0)) // losses never improve it
        assertEquals(WifiRating.GOOD, WifiRating.of(null, 100, 0.0)) // no RSSI: losses only
        assertEquals(WifiRating.NONE, WifiRating.of(null, 0, 0.0))
    }

    @Test
    fun `report json - summary, points and 1 s buckets`() {
        val rec = WifiRecording(
            serial = "6009511745", started = "2026-12-03T18:40:00+01:00", ssid = "smartex7011-1", method = "icmp",
            intervalMs = 100, timeoutMs = 1000, durationMs = 2500,
            probes = probes(*Array(25) { i -> if (i == 12) null else 3f + i % 3 }),
            radio = listOf(RadioSample(0, -61, 72, 2437), RadioSample(1500, -65, 65, 2437)),
            points = listOf(MeasurePoint("Keller", 1000, 2000)),
        )
        val json = rec.toJson()
        assertEquals(1, json["version"]!!.jsonPrimitive.int)
        assertEquals(2.5, json["duration_s"]!!.jsonPrimitive.double)
        assertEquals(2437, json["frequency_mhz"]!!.jsonPrimitive.int)
        assertEquals("icmp", json["probe"]!!.jsonObject["method"]!!.jsonPrimitive.content)

        val summary = json["summary"]!!.jsonObject
        assertEquals(25, summary["sent"]!!.jsonPrimitive.int)
        assertEquals(1, summary["lost"]!!.jsonPrimitive.int)
        assertEquals(4.0, summary["loss_pct"]!!.jsonPrimitive.double)
        assertEquals("fair", summary["rating"]!!.jsonPrimitive.content) // RSSI good, but 4 % lost

        val point = json["points"]!!.jsonArray.single().jsonObject
        assertEquals("Keller", point["label"]!!.jsonPrimitive.content)
        assertEquals(1.0, point["start_s"]!!.jsonPrimitive.double)
        assertEquals(2.0, point["end_s"]!!.jsonPrimitive.double)
        assertEquals(10, point["summary"]!!.jsonObject["sent"]!!.jsonPrimitive.int)
        assertEquals(1, point["summary"]!!.jsonObject["lost"]!!.jsonPrimitive.int)

        val series = json["series"]!!.jsonObject
        assertEquals(1.0, series["bucket_s"]!!.jsonPrimitive.double)
        assertEquals(listOf(0.0, 1.0, 2.0), series["t_s"]!!.jsonArray.map { it.jsonPrimitive.double })
        assertEquals(listOf(10, 10, 5), series["sent"]!!.jsonArray.map { it.jsonPrimitive.int })
        assertEquals(listOf(0, 1, 0), series["lost"]!!.jsonArray.map { it.jsonPrimitive.int })
        assertEquals(listOf(-61, -65, null), series["rssi_dbm"]!!.jsonArray.map { if (it is JsonNull) null else it.jsonPrimitive.int })
        // All series have the same length.
        assertEquals(setOf(3), series.filterValues { it is JsonArray }.values.map { (it as JsonArray).size }.toSet())
    }

    @Test
    fun `report json - open point ends with the measurement, series stay under the limit`() {
        val hours = 3L
        val duration = hours * 3600_000
        val rec = WifiRecording(
            serial = "1", started = "x", ssid = null, method = "tcp", intervalMs = 100, timeoutMs = 1000, durationMs = duration,
            probes = (0 until duration step 1000).map { Probe(it, 5f) }, radio = emptyList(),
            points = listOf(MeasurePoint("A", 0, null)),
        )
        val json = rec.toJson()
        assertEquals(duration / 1000.0, (json["points"]!!.jsonArray.single() as JsonObject)["end_s"]!!.jsonPrimitive.double)
        val series = json["series"]!!.jsonObject
        assertEquals(3.0, series["bucket_s"]!!.jsonPrimitive.double)
        assertEquals(WifiRecording.MAX_BUCKETS, series["t_s"]!!.jsonArray.size)
        assertEquals(JsonNull, json["frequency_mhz"])
    }

    @Test
    fun `first index from - binary search on sorted times`() {
        val list = listOf(0L, 100L, 100L, 300L)
        assertEquals(0, WifiMeter.firstIndexFrom(list, -5) { it })
        assertEquals(1, WifiMeter.firstIndexFrom(list, 100) { it })
        assertEquals(3, WifiMeter.firstIndexFrom(list, 101) { it })
        assertEquals(4, WifiMeter.firstIndexFrom(list, 301) { it })
    }
}
