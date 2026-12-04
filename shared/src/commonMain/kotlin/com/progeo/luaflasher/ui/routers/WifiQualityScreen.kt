package com.progeo.luaflasher.ui.routers

import com.progeo.luaflasher.ui.KeepScreenOn
import com.progeo.luaflasher.platform.fixed
import com.progeo.luaflasher.LocalAppGraph
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.progeo.core.ui.MessageCard
import com.progeo.core.ui.Section
import com.progeo.core.ui.theme.ProGeoColors
import com.progeo.core.ui.theme.StatusColors
import com.progeo.lang.tr
import com.progeo.luaflasher.router.wifi.MeasurePoint
import com.progeo.luaflasher.router.wifi.Probe
import com.progeo.luaflasher.router.wifi.RadioSample
import com.progeo.luaflasher.router.wifi.SecondBucket
import com.progeo.luaflasher.router.wifi.WifiMeter
import com.progeo.luaflasher.router.wifi.WifiMeterUi
import com.progeo.luaflasher.router.wifi.WifiRating
import com.progeo.luaflasher.router.wifi.WifiStats
import com.progeo.teltonika.api.RouterException
import kotlin.math.log10

/** The time span the charts show. */
private enum class Window(val ms: Long?, private val en: String, private val de: String) {
    MIN1(60_000, "1 min", "1 Min."),
    MIN5(WifiMeter.RECENT_MS, "5 min", "5 Min."),
    ALL(null, "All", "Alles"),
    ;

    val label: String get() = tr(en, de)
}

/**
 * Wi-Fi quality of the open router, measured on the phone: a ping to the router every 100 ms (each
 * one drawn) and Android's RSSI and link speed. Measuring points split a walk through the building
 * into named places with their own figures. The last measurement goes with the installation report.
 * The screen stays on while it is open; leaving it stops the measurement.
 */
@Composable
fun WifiQualityScreen(onBack: () -> Unit) {
    val graph = LocalAppGraph.current
    val controller = graph.router
    val m by controller.wifi.state.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var window by remember { mutableStateOf(Window.MIN1) }
    var naming by remember { mutableStateOf(false) }

    fun start() {
        error = try {
            controller.startWifiMeasurement()
            null
        } catch (e: RouterException) {
            e.message
        }
    }

    KeepScreenOn(true)
    DisposableEffect(Unit) {
        onDispose { controller.stopWifiMeasurement() }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back", "Zurück")) }
            Text(tr("Wi-Fi quality", "WLAN-Qualität"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text(formatDuration(m.elapsedMs), style = MaterialTheme.typography.titleMedium)
        }
        (error ?: m.error)?.let { MessageCard(it) }

        if (!m.running && m.stats == null) {
            Text(
                tr(
                    "Measures the router's Wi-Fi where the phone is: a ping to the router every 0.1 s (delay, jitter, " +
                        "losses) and the signal strength. Walk to the places where devices will sit and start a measuring " +
                        "point at each, then wait about 30 s there.",
                    "Misst das WLAN des Routers dort, wo das Handy ist: alle 0,1 s ein Ping zum Router (Verzögerung, " +
                        "Schwankung, Verluste) und die Signalstärke. Geh zu den Stellen, an denen Geräte sitzen werden, " +
                        "starte dort jeweils einen Messpunkt und warte etwa 30 s.",
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m.running) {
                Button(onClick = { controller.stopWifiMeasurement() }) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Stop", "Stopp"))
                }
                OutlinedButton(onClick = { naming = true }) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Measuring point", "Messpunkt"))
                }
            } else {
                Button(onClick = ::start) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (m.stats == null) tr("Start", "Starten") else tr("New measurement", "Neue Messung"))
                }
            }
        }

        if (m.running || m.stats != null) {
            Now(m)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Window.entries.forEach { w -> FilterChip(selected = window == w, onClick = { window = w }, label = { Text(w.label) }) }
            }
            ChartTitle(
                if (window == Window.ALL) {
                    tr("Delay to the router (per second: median and maximum, log. scale)", "Verzögerung zum Router (je Sekunde: Median und Maximum, log. Skala)")
                } else {
                    tr("Delay to the router (each ping, log. scale)", "Verzögerung zum Router (jeder Ping, log. Skala)")
                },
            )
            val textMeasurer = rememberTextMeasurer()
            val axisStyle = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val grid = MaterialTheme.colorScheme.outlineVariant
            val lossColor = MaterialTheme.colorScheme.error
            val pointColor = MaterialTheme.colorScheme.primary
            Canvas(Modifier.fillMaxWidth().height(220.dp)) {
                val span = span(m, window)
                rttGrid(textMeasurer, axisStyle, grid)
                if (window == Window.ALL) {
                    rttOverview(m.overview, span, lossColor)
                } else {
                    rttProbes(m.recent, span, lossColor)
                }
                pointMarks(m.points, span, pointColor, textMeasurer, axisStyle)
            }
            ChartTitle(tr("Signal strength at the phone (RSSI)", "Signalstärke am Handy (RSSI)"))
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                val span = span(m, window)
                rssiBands(textMeasurer, axisStyle)
                if (window == Window.ALL) {
                    rssiLine(m.overview.mapNotNull { b -> b.rssiDbm?.let { b.tMs to it } }, span)
                } else {
                    rssiLine(m.recentRadio.mapNotNull { r -> r.rssiDbm?.let { r.tMs to it } }, span)
                }
                pointMarks(m.points, span, pointColor, null, axisStyle)
            }
            Text(
                tr(
                    "Good for devices: RSSI -67 dBm or better, no losses, delay mostly under 20 ms. " +
                        "Single spikes are normal; frequent losses or long stretches over 100 ms are not.",
                    "Gut für Geräte: RSSI -67 dBm oder besser, keine Verluste, Verzögerung meist unter 20 ms. " +
                        "Einzelne Spitzen sind normal, häufige Verluste oder lange Strecken über 100 ms nicht.",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            m.stats?.let { StatsSection(tr("Whole measurement", "Gesamte Messung"), it, m) }
            if (m.points.isNotEmpty()) Points(m, onEnd = { controller.wifi.endPoint() })
            if (!m.running && m.recording != null) {
                Text(
                    tr(
                        "This measurement goes with the installation report (router page, \"Report\").",
                        "Diese Messung geht mit dem Installationsbericht mit (Router-Seite, \"Bericht\").",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    if (naming) {
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(tr("New measuring point", "Neuer Messpunkt")) },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(tr("Place (e.g. basement, sensor 3)", "Ort (z. B. Keller, Sensor 3)")) },
                    singleLine = true,
                )
            },
            confirmButton = { TextButton(onClick = { naming = false; controller.wifi.startPoint(label) }) { Text(tr("Start", "Starten")) } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(tr("Cancel", "Abbrechen")) } },
        )
    }
}

/** The last ten seconds: rating in large letters and the current values. */
@Composable
private fun Now(m: WifiMeterUi) {
    val from = m.elapsedMs - 10_000
    val now = WifiStats.of(m.recent.filter { it.tMs >= from }, m.recentRadio.filter { it.tMs >= from })
    val rating = if (now.sent == 0 && now.rssiMedianDbm == null) WifiRating.NONE else now.rating
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(rating.label, fontSize = 44.sp, fontWeight = FontWeight.Bold, color = ratingColor(rating, MaterialTheme.colorScheme.error))
        Text(
            listOfNotNull(
                m.current?.rssiDbm?.let { "RSSI $it dBm" },
                now.rttMedianMs?.let { it.toDouble().fixed(1) + " ms" },
                tr("loss", "Verlust") + " " + now.lossPct.toDouble().fixed(1) + " %",
            ).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            listOfNotNull(
                m.current?.linkMbps?.let { "$it Mbit/s" },
                m.current?.frequencyMhz?.let(::band),
                m.method?.let { if (it == "icmp") "Ping" else tr("TCP (no ping allowed)", "TCP (kein Ping erlaubt)") },
                tr("last 10 s", "letzte 10 s"),
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StatsSection(title: String, s: WifiStats, m: WifiMeterUi) {
    Section(title) {
        Text(s.rating.label, style = MaterialTheme.typography.headlineSmall, color = ratingColor(s.rating, MaterialTheme.colorScheme.error))
        StatsLines(s)
        Text(
            tr("${s.sent} pings in ${formatDuration(m.elapsedMs)}", "${s.sent} Pings in ${formatDuration(m.elapsedMs)}"),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StatsLines(s: WifiStats) {
    Text(
        listOfNotNull(
            s.rssiMedianDbm?.let { "RSSI $it dBm (${s.rssiMinDbm} … ${s.rssiMaxDbm})" },
            s.linkMedianMbps?.let { "$it Mbit/s" },
        ).joinToString(" · ").ifEmpty { tr("No signal values from Android.", "Keine Signalwerte von Android.") },
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        listOfNotNull(
            tr("lost", "verloren") + " ${s.lost}/${s.sent} (" + s.lossPct.toDouble().fixed(2) + " %)",
            s.rttMedianMs?.let { tr("median", "Median") + " " + it.toDouble().fixed(1) + " ms" },
            s.rttP95Ms?.let { "95 % " + it.toDouble().fixed(1) + " ms" },
            s.rttMaxMs?.let { "max " + it.toDouble().fixed(0) + " ms" },
            s.jitterMs?.let { "Jitter " + it.toDouble().fixed(1) + " ms" },
        ).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Points(m: WifiMeterUi, onEnd: () -> Unit) {
    Section(tr("Measuring points", "Messpunkte")) {
        m.points.forEachIndexed { i, p ->
            val s = m.pointStats.getOrNull(i)
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${i + 1}. ${p.label}",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    s?.let { Text(it.rating.label, color = ratingColor(it.rating, MaterialTheme.colorScheme.error), fontWeight = FontWeight.Bold) }
                }
                Text(
                    "${formatDuration(p.startMs)} – ${p.endMs?.let(::formatDuration) ?: tr("running", "läuft")}",
                    style = MaterialTheme.typography.bodySmall,
                )
                s?.let { StatsLines(it) }
                if (p.endMs == null && m.running) TextButton(onClick = onEnd) { Text(tr("End this point", "Punkt beenden")) }
            }
        }
    }
}

@Composable
private fun ChartTitle(text: String) = Text(text, style = MaterialTheme.typography.labelLarge)

@Composable
private fun ratingColor(r: WifiRating, fallback: Color): Color = when (r) {
    WifiRating.EXCELLENT, WifiRating.GOOD -> StatusColors.ok
    WifiRating.FAIR -> StatusColors.warn
    WifiRating.POOR, WifiRating.NONE -> fallback
}

private fun band(mhz: Int): String = when {
    mhz in 2400..2500 -> "2,4 GHz · " + tr("channel", "Kanal") + " ${(mhz - 2407) / 5}"
    mhz in 4900..5900 -> "5 GHz · " + tr("channel", "Kanal") + " ${(mhz - 5000) / 5}"
    mhz in 5925..7125 -> "6 GHz"
    else -> "$mhz MHz"
}

private fun formatDuration(ms: Long): String {
    val s = ms / 1000
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
}

// --- charts -------------------------------------------------------------------------------------

/** The time span shown: the last [Window.ms], or the whole run. */
private class Span(val from: Long, val to: Long) {
    fun x(tMs: Long, width: Float): Float = ((tMs - from).toFloat() / (to - from).coerceAtLeast(1)) * width
}

private fun span(m: WifiMeterUi, w: Window): Span {
    val to = maxOf(m.elapsedMs, w.ms ?: 10_000)
    return Span(if (w.ms == null) 0 else to - w.ms, to)
}

/** Room for the axis labels left of the plot. */
private val DrawScope.left: Float get() = 52.dp.toPx()
private const val RTT_MIN = 0.3f
private const val RTT_MAX = 1000f
private val RttProbe = ProGeoColors.Orange

/** y of [rttMs] on the log scale 1 … 1000 ms (values outside are clamped). */
private fun DrawScope.rttY(rttMs: Float): Float {
    val v = rttMs.coerceIn(RTT_MIN, RTT_MAX)
    val f = (log10(v) - log10(RTT_MIN)) / (log10(RTT_MAX) - log10(RTT_MIN))
    return size.height * (1f - f)
}

private fun DrawScope.rttGrid(tm: TextMeasurer, style: TextStyle, grid: Color) {
    listOf(1f, 10f, 100f, 1000f).forEach { v ->
        val y = rttY(v)
        drawLine(grid, Offset(left, y), Offset(size.width, y), strokeWidth = 1f)
        val label = tm.measure(if (v >= 1000f) "1 s" else "${v.toInt()} ms", style)
        drawText(label, topLeft = Offset(0f, (y - label.size.height / 2f).coerceIn(0f, size.height - label.size.height)))
    }
}

private fun DrawScope.plotWidth() = size.width - left

/** Every ping as a dot; losses as red ticks at the top. */
private fun DrawScope.rttProbes(probes: List<Probe>, span: Span, loss: Color) {
    val w = plotWidth()
    val dots = ArrayList<Offset>(probes.size)
    probes.forEach { p ->
        if (p.tMs < span.from) return@forEach
        val x = left + span.x(p.tMs, w)
        val rtt = p.rttMs
        if (rtt == null) {
            drawLine(loss, Offset(x, 0f), Offset(x, size.height * 0.12f), strokeWidth = 2f)
        } else {
            dots += Offset(x, rttY(rtt))
        }
    }
    drawPoints(dots, PointMode.Points, RttProbe, strokeWidth = 4f, cap = StrokeCap.Round)
}

/** Per second: the range up to the maximum as a bar, the median as a line, losses in red. */
private fun DrawScope.rttOverview(buckets: List<SecondBucket>, span: Span, loss: Color) {
    val w = plotWidth()
    val barWidth = (w / ((span.to - span.from) / 1000f)).coerceIn(1f, 6f)
    val median = Path()
    var started = false
    buckets.forEach { b ->
        val x = left + span.x(b.tMs + 500, w)
        if (b.lost > 0) {
            val share = b.lost.toFloat() / b.sent.coerceAtLeast(1)
            drawLine(loss, Offset(x, 0f), Offset(x, size.height * (0.05f + 0.25f * share)), strokeWidth = barWidth)
        }
        val med = b.rttMedianMs ?: run { started = false; return@forEach }
        b.rttMaxMs?.let { max -> drawLine(RttProbe.copy(alpha = 0.35f), Offset(x, rttY(max)), Offset(x, rttY(med)), strokeWidth = barWidth) }
        val y = rttY(med)
        if (started) median.lineTo(x, y) else median.moveTo(x, y)
        started = true
    }
    drawPath(median, RttProbe, style = Stroke(width = 3f))
}

private const val RSSI_TOP = -30f
private const val RSSI_BOTTOM = -90f

private fun DrawScope.rssiY(dbm: Float): Float =
    size.height * ((RSSI_TOP - dbm.coerceIn(RSSI_BOTTOM, RSSI_TOP)) / (RSSI_TOP - RSSI_BOTTOM))

/** Background bands: excellent (-60), good (-67), fair (-75), poor. */
private fun DrawScope.rssiBands(tm: TextMeasurer, style: TextStyle) {
    val bands = listOf(
        Triple(RSSI_TOP, -60f, StatusColors.ok.copy(alpha = 0.16f)),
        Triple(-60f, -67f, StatusColors.ok.copy(alpha = 0.08f)),
        Triple(-67f, -75f, StatusColors.warn.copy(alpha = 0.14f)),
        Triple(-75f, RSSI_BOTTOM, Color.Red.copy(alpha = 0.10f)),
    )
    bands.forEach { (top, bottom, color) ->
        val y1 = rssiY(top)
        drawRect(color, topLeft = Offset(left, y1), size = Size(plotWidth(), rssiY(bottom) - y1))
    }
    listOf(-30f, -60f, -67f, -75f, -90f).forEach { v ->
        val label = tm.measure("${v.toInt()}", style)
        drawText(label, topLeft = Offset(0f, (rssiY(v) - label.size.height / 2f).coerceIn(0f, size.height - label.size.height)))
    }
}

private fun DrawScope.rssiLine(values: List<Pair<Long, Int>>, span: Span) {
    val w = plotWidth()
    val path = Path()
    var started = false
    var lastY = 0f
    values.forEach { (t, dbm) ->
        if (t < span.from) return@forEach
        val x = left + span.x(t, w)
        val y = rssiY(dbm.toFloat())
        if (!started) path.moveTo(x, y) else { path.lineTo(x, lastY); path.lineTo(x, y) }
        started = true
        lastY = y
    }
    drawPath(path, ProGeoColors.Blue, style = Stroke(width = 3f))
}

/** Start of each measuring point as a vertical line, with its number. */
private fun DrawScope.pointMarks(points: List<MeasurePoint>, span: Span, color: Color, tm: TextMeasurer?, style: TextStyle) {
    val w = plotWidth()
    points.forEachIndexed { i, p ->
        if (p.startMs < span.from) return@forEachIndexed
        val x = left + span.x(p.startMs, w)
        drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2f)
        tm?.let { drawText(it.measure("${i + 1}", style.copy(color = color, fontWeight = FontWeight.Bold)), topLeft = Offset(x + 4f, size.height - 16.dp.toPx())) }
    }
}
