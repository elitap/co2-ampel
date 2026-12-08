package io.github.elitap.co2ampel.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elitap.co2ampel.R
import io.github.elitap.co2ampel.domain.Advice
import io.github.elitap.co2ampel.domain.DayAheadPrices
import io.github.elitap.co2ampel.domain.advice
import io.github.elitap.co2ampel.domain.Level
import io.github.elitap.co2ampel.domain.NightRest
import io.github.elitap.co2ampel.domain.PriceWindow
import io.github.elitap.co2ampel.domain.ctPerKwh
import io.github.elitap.co2ampel.domain.formatClock
import io.github.elitap.co2ampel.domain.formatDayClock
import io.github.elitap.co2ampel.ui.theme.LocalCo2Colors
import io.github.elitap.co2ampel.ui.theme.levelColor
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Preis in ct/kWh mit einer Nachkommastelle, z. B. "8,1". */
fun formatCt(eurPerMwh: Double, locale: Locale = Locale.getDefault()): String =
    String.format(locale, "%.1f", ctPerKwh(eurPerMwh))

/** Unteres Drittel der Spanne grün, mittleres gelb, oberes rot. */
private fun priceLevel(v: Double, min: Double, max: Double): Level {
    if (max - min < 1e-6) return Level.YELLOW
    val f = (v - min) / (max - min)
    return when {
        f < 1.0 / 3 -> Level.GREEN
        f < 2.0 / 3 -> Level.YELLOW
        else -> Level.RED
    }
}

/** Abschnitt "Strompreis (Day-Ahead)" für die gewählte Zone. [bzn] null = Land mit mehreren Gebotszonen. */
@Composable
fun PriceSection(
    bzn: String?,
    prices: DayAheadPrices?,
    loading: Boolean,
    now: Instant,
    night: NightRest? = null,
    waitCt: Double = 2.0,
    redCt: Double = 5.0,
) {
    val colors = LocalCo2Colors.current
    val muted = MaterialTheme.typography.bodyMedium
    when {
        bzn == null -> {
            Text(stringResource(R.string.price_pick_subzone), color = colors.muted, style = muted)
            return
        }
        prices == null -> {
            Text(stringResource(if (loading) R.string.price_loading else R.string.price_missing),
                color = colors.muted, style = muted)
            return
        }
    }
    val p = prices ?: return
    val zone = ZoneId.systemDefault()
    val points = p.points
    val min = points.minOf { it.eurPerMwh }
    val max = points.maxOf { it.eurPerMwh }
    val nowIndex = p.indexAt(now)
    var selected by remember(p) { mutableIntStateOf(if (nowIndex >= 0) nowIndex else 0) }
    val sel = points[selected.coerceIn(0, points.lastIndex)]
    val selEnd = points.getOrNull(selected + 1)?.start ?: sel.start.plusSeconds(900)
    val unit = stringResource(R.string.price_unit)

    // Empfehlung wie auf der WostAnzeige: günstigstes Fenster ab jetzt und was Warten spart.
    val advice = p.advice(now, night, zone, waitCt, redCt)
    val cheap = advice?.window
    Column(Modifier.fillMaxWidth()) {
        if (advice != null) AdviceBox(advice, zone)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatCt(sel.eurPerMwh), color = levelColor(priceLevel(sel.eurPerMwh, min, max)),
                fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Text(" $unit", color = colors.fg, fontSize = 16.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        Text(
            stringResource(
                if (selected == nowIndex) R.string.price_now else R.string.price_at,
                formatDayClock(sel.start, zone),
                formatClock(selEnd, zone),
            ),
            color = colors.fg,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        val minP = points.minBy { it.eurPerMwh }
        val maxP = points.maxBy { it.eurPerMwh }
        Text(
            stringResource(R.string.price_range, formatCt(min), formatDayClock(minP.start, zone),
                formatCt(max), formatDayClock(maxP.start, zone)),
            color = colors.muted,
            style = muted,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
        )
        PriceBars(p, min, max, selected, nowIndex, cheap) { selected = it }
        Text(stringResource(R.string.price_note, p.bzn), color = colors.muted,
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun PriceBars(
    p: DayAheadPrices,
    min: Double,
    max: Double,
    selected: Int,
    nowIndex: Int,
    cheap: PriceWindow?,
    onSelect: (Int) -> Unit,
) {
    val colors = LocalCo2Colors.current
    val zone = ZoneId.systemDefault()
    val n = p.points.size
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(color = colors.fg, fontSize = 11.sp)
    val description = stringResource(R.string.price_chart_description, formatCt(min), formatCt(max))
    val lo = minOf(0.0, min)
    val hi = maxOf(max, 0.0).let { if (it - lo < 1e-6) lo + 1 else it }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(160.dp)
            .semantics { contentDescription = description }
            .pointerInput(p) {
                detectTapGestures(onPress = { onSelect(((it.x / size.width) * n).toInt().coerceIn(0, n - 1)) })
            }
            .pointerInput(p) {
                detectHorizontalDragGestures(
                    onDragStart = { onSelect(((it.x / size.width) * n).toInt().coerceIn(0, n - 1)) },
                ) { change, _ ->
                    change.consume()
                    onSelect(((change.position.x / size.width) * n).toInt().coerceIn(0, n - 1))
                }
            },
    ) {
        val bottomPad = 18.dp.toPx()
        val h = size.height - bottomPad
        val bw = size.width / n
        fun y(v: Double) = (h * (1 - (v - lo) / (hi - lo))).toFloat()
        val zeroY = y(0.0)
        // günstigstes Fenster hinterlegen
        if (cheap != null) {
            val a = p.points.indexOfFirst { !it.start.isBefore(cheap.start) }
            val b = p.points.indexOfLast { it.start.isBefore(cheap.end) }
            if (a >= 0 && b >= a) {
                drawRect(levelColor(Level.GREEN).copy(alpha = 0.18f), topLeft = Offset(a * bw, 0f),
                    size = Size((b - a + 1) * bw, h))
            }
        }
        for ((i, pt) in p.points.withIndex()) {
            val top = minOf(y(pt.eurPerMwh), zeroY)
            val height = maxOf(kotlin.math.abs(y(pt.eurPerMwh) - zeroY), 1f)
            val c = levelColor(priceLevel(pt.eurPerMwh, min, max))
            drawRect(
                if (i == selected) colors.fg else if (i < nowIndex) c.copy(alpha = 0.45f) else c,
                topLeft = Offset(i * bw, top),
                size = Size(maxOf(bw - 0.5f, 0.5f), height),
            )
        }
        drawLine(colors.fg.copy(alpha = 0.3f), Offset(0f, zeroY), Offset(size.width, zeroY), 1.dp.toPx())
        if (nowIndex >= 0) {
            val x = nowIndex * bw + bw / 2
            drawLine(colors.fg.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, h), 1.dp.toPx())
        }
        val first = measurer.measure(formatClock(p.points.first().start, zone), axisStyle)
        val last = measurer.measure(formatClock(p.points.last().start.plusSeconds(900), zone), axisStyle)
        drawText(first, topLeft = Offset(0f, size.height - first.size.height))
        drawText(last, topLeft = Offset(size.width - last.size.width, size.height - last.size.height))
    }
}

/**
 * Handlungsempfehlung wie auf der WostAnzeige: grün = jetzt einschalten, orange = lieber warten,
 * rot = nur das Nötigste. Darunter die günstigste Zeit ab jetzt und was Warten spart.
 */
@Composable
private fun AdviceBox(a: Advice, zone: ZoneId) {
    val colors = LocalCo2Colors.current
    val w = a.window
    val title = when {
        w == null -> stringResource(R.string.advice_over)
        a.now -> stringResource(R.string.advice_now)
        a.level == Level.GREEN -> stringResource(R.string.advice_ok)
        a.level == Level.YELLOW -> stringResource(R.string.advice_wait, formatClock(w.start, zone))
        else -> stringResource(R.string.advice_red)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(title, color = levelColor(a.level), fontSize = 22.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (w != null) {
            Text(stringResource(R.string.price_cheapest_title), color = colors.fg, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp))
            Text(
                stringResource(R.string.price_cheapest_time, formatClock(w.start, zone), formatClock(w.end, zone)),
                color = levelColor(Level.GREEN),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            val avg = stringResource(R.string.price_cheapest_avg, formatCt(w.avgEurPerMwh))
            val save = if (!a.now && a.savingsCt >= 0.05)
                " " + stringResource(R.string.advice_savings, String.format(Locale.getDefault(), "%.1f", a.savingsCt))
            else ""
            Text(avg + save, color = colors.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
