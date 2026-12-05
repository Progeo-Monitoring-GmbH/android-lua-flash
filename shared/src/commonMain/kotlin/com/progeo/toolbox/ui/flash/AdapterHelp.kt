package com.progeo.toolbox.ui.flash

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.progeo.core.ui.theme.ProGeoColors
import com.progeo.lang.tr
import com.progeo.toolbox.LocalAppGraph

private val TabletBody = Color(0xFF0B3659)
private val TabletScreen = Color(0xFFF2F0EF)
private val OtgPlug = Color(0xFF8A8A8A)
private val PlugEdge = Color(0xFF9A9A9A)
private val Done = Color(0xFF2E7D3A)
private val SocketHole = Color(0xFF4A4A4A)

/** The ProGeo design system's ease-out: engineered, no overshoot. */
private val Ease = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)

/** One loop of the animation; the steps below follow the same clock. */
private const val LOOP_MS = 6000

/** 0 → 1 while [t] runs from [from] to [to]. */
private fun ramp(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)

/** The step the animation shows at [t] (0..2), or -1 in the pause at the end of the loop. */
private fun stepAt(t: Float) = when {
    t < 0.32f -> 0
    t < 0.57f -> 1
    t < 0.92f -> 2
    else -> -1
}

/**
 * The adapter line of the flash setup and of "Read from controller": the attached adapter's
 * [label], else [AdapterHelp]. Without USB serial at all (iOS) the plain hint stays.
 */
@Composable
fun AdapterStatus(label: String?) {
    val usb = LocalAppGraph.current.usb
    when {
        label != null -> Text("Adapter: $label")
        usb.supported -> AdapterHelp(onRetry = usb::refresh)
        else -> Text(
            tr(
                "No USB serial adapter found. Use an OTG adapter and a data cable.",
                "Kein USB-Seriell-Adapter gefunden. Verwende einen OTG-Adapter und ein Datenkabel.",
            ),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * Shown while no USB serial adapter is attached: how to connect the board, step by step, and a
 * "search again" button. The list is found again by itself on attach and detach; [onRetry] is for
 * adapters the system missed.
 */
@Composable
fun AdapterHelp(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "adapter").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(LOOP_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "adapter-loop",
    )
    val active = stepAt(t)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Connect the adapter", "Adapter anschließen"), style = MaterialTheme.typography.titleLarge)
        // On tablets the full width would make it take a third of the screen.
        AdapterIllustration(t, Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StepRow(
                1, active == 0,
                tr("Adapter pins into the socket", "Adapter-Pins in die Buchsenleiste"),
                tr("6 pins into the 6-way socket on the board edge, GND to GND.", "6 Pins in die 6-polige Buchse am Board-Rand, GND auf GND."),
            )
            StepRow(
                2, active == 1,
                tr("Plug in the data cable", "Datenkabel einstecken"),
                tr("Charging-only cables carry no data.", "Reine Ladekabel übertragen keine Daten."),
            )
            StepRow(
                3, active == 2,
                tr("To the phone or tablet via OTG", "Über OTG ans Handy oder Tablet"),
                tr("USB-C OTG adapter or OTG cable.", "USB-C-OTG-Adapter oder OTG-Kabel."),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp, color = ProGeoColors.Orange)
            Text(
                tr("Searching for the adapter…", "Suche Adapter …"),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text(tr("Search again", "Erneut suchen")) }
    }
}

@Composable
private fun StepRow(number: Int, active: Boolean, title: String, detail: String) {
    // Calm on purpose: the steps change every two seconds, so only a slow tint and the number's
    // colour (the orange of the picture's badges) follow the animation.
    val background by animateColorAsState(
        // Fade the alpha of one colour: from Color.Transparent (black) it would pass through grey.
        MaterialTheme.colorScheme.surface.copy(alpha = if (active) 0.55f else 0f),
        tween(600, easing = Ease),
        label = "step-bg",
    )
    val badge by animateColorAsState(
        if (active) ProGeoColors.Orange else MaterialTheme.colorScheme.primary,
        tween(600, easing = Ease),
        label = "step-badge",
    )
    Surface(
        color = background,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(26.dp).background(badge, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("$number", color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * The whole chain, drawn in a 350 × 240 grid: board on the right with its 6-way socket, the
 * USB-UART adapter with its 6-pin header, the data cable and the phone or tablet with its OTG
 * adapter. One loop of [t] (0..1): (1) the adapter moves in until its pins sit in the socket,
 * (2) the cable runs to the OTG adapter, (3) the OTG adapter lights up and the screen shows a
 * tick; then everything fades and restarts.
 */
@Composable
fun AdapterIllustration(t: Float, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val badgeStyle = MaterialTheme.typography.labelLarge.copy(color = Color.White, fontWeight = FontWeight.Bold)
    val description = tr(
        "Setup: the USB serial adapter's 6 pins into the board's 6-way socket, the data cable to the OTG adapter, the OTG adapter into the phone or tablet.",
        "Aufbau: die 6 Pins des USB-Seriell-Adapters in die 6-polige Buchsenleiste des Boards, Datenkabel zum OTG-Adapter, OTG-Adapter ins Handy oder Tablet.",
    )

    // Same timings as the approved design (B · Ganze Kette).
    val shown = ramp(t, 0f, 0.05f) * (1 - ramp(t, 0.92f, 0.98f))
    val slide = -36f * (1 - Ease.transform(ramp(t, 0.10f, 0.28f)))
    val cable = Ease.transform(ramp(t, 0.30f, 0.55f))
    val headerRing = ramp(t, 0.10f, 0.16f) * (1 - ramp(t, 0.30f, 0.36f))
    val otgRing = ramp(t, 0.55f, 0.62f) * (1 - ramp(t, 0.86f, 0.92f))
    val tick = ramp(t, 0.66f, 0.74f) * (1 - ramp(t, 0.90f, 0.96f))

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(350f / 240f)
            .semantics { contentDescription = description },
    ) {
        val g = Grid(this, size.width / 350f)
        val s = g.s

        // board: right edge leaves the picture
        g.rect(236f, 24f, 130f, 196f, Pcb, r = 5f)
        g.rect(236f, 24f, 130f, 196f, PcbEdge, r = 5f, style = g.stroke(1.5f))
        g.rect(241f, 30f, 9f, 13f, JumperCap, r = 2f)
        g.rect(262f, 46f, 58f, 58f, OledScreen, r = 3f)
        g.rect(262f, 46f, 58f, 58f, OledFrame, r = 3f, style = g.stroke(1f))
        g.rect(282f, 130f, 30f, 26f, Black, r = 2f)
        for (i in 0..6) g.circle(268f + i * 12f, 204f, 2.5f, Gold)

        // phone or tablet with the OTG adapter at the bottom
        g.rect(8f, 40f, 82f, 124f, TabletBody, r = 10f)
        g.rect(14f, 48f, 70f, 104f, TabletScreen, r = 4f)
        if (tick > 0f) {
            g.circle(49f, 100f, 16f, Done, alpha = tick)
            val check = Path().apply {
                moveTo(41f * s, 100f * s)
                lineTo(47f * s, 106f * s)
                lineTo(58f * s, 94f * s)
            }
            drawPath(check, Color.White, alpha = tick, style = Stroke(3f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        g.rect(42f, 164f, 14f, 16f, OtgPlug, r = 2f)
        g.circle(49f, 172f, 17f, ProGeoColors.Orange, style = g.stroke(2.5f), alpha = otgRing)

        // data cable from the adapter's USB plug to the OTG adapter, drawn as it runs
        if (cable > 0f) {
            val path = Path().apply {
                moveTo(176f * s, 128f * s)
                cubicTo(150f * s, 128f * s, 150f * s, 190f * s, 115f * s, 210f * s)
                cubicTo(80f * s, 230f * s, 52f * s, 222f * s, 49f * s, 180f * s)
            }
            val measure = PathMeasure().apply { setPath(path, false) }
            val part = Path()
            measure.getSegment(0f, measure.length * cable, part, true)
            drawPath(part, Black, alpha = shown, style = Stroke(6f * s, cap = StrokeCap.Round))
        }

        // the USB-UART adapter with its 6-pin header, hovering in (shadow) until its pins sit in the socket
        translate(left = slide * s) {
            val a = Grid(this, s)
            val lift = slide / -36f
            a.rect(186f + 1f + 4f * lift, 92f + 1f + 4f * lift, 44f, 68f, Color.Black, r = 3f, alpha = shown * (0.12f + 0.18f * lift))
            a.rect(174f, 120f, 14f, 16f, Pad, r = 2f, alpha = shown)
            a.rect(174f, 120f, 14f, 16f, PlugEdge, r = 2f, style = a.stroke(0.8f), alpha = shown)
            a.rect(186f, 92f, 42f, 68f, Adapter, r = 3f, alpha = shown)
            a.rect(196f, 115f, 18f, 18f, Black, r = 1.5f, alpha = shown)
            // narrow plastic spacer, then the 6 pins reaching over the board edge into the socket
            a.rect(225f, 96f, 5f, 60f, Black2, r = 1f, alpha = shown)
            for (i in 0..5) {
                val y = (101.5f + i * 10f) * s
                drawLine(Gold, Offset(222f * s, y), Offset(245f * s, y), strokeWidth = 3.2f * s, cap = StrokeCap.Round, alpha = shown)
            }
        }
        // the board's black 6-way socket on its left edge, drawn over the adapter so the pin ends go into it
        g.rect(237f, 95f, 13f, 62f, Black, r = 1.5f)
        for (i in 0..5) g.rect(241f, 100f + i * 10f, 4f, 3f, SocketHole, r = 0.5f)
        g.rect(216f, 86f, 40f, 80f, ProGeoColors.Orange, r = 8f, style = g.stroke(2.5f), alpha = headerRing)

        // numbered badges for the three steps
        listOf(Offset(232f, 74f), Offset(150f, 222f), Offset(22f, 186f)).forEachIndexed { i, c ->
            g.circle(c.x, c.y, 10f, ProGeoColors.Orange)
            val layout = measurer.measure("${i + 1}", badgeStyle.merge(TextStyle(fontSize = (12f * s).toSp())))
            drawText(layout, topLeft = Offset(c.x * s - layout.size.width / 2f, c.y * s - layout.size.height / 2f))
        }
    }
}
