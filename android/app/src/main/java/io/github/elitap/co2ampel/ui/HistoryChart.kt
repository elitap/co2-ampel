package io.github.elitap.co2ampel.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import io.github.elitap.co2ampel.domain.HistoryPoint
import io.github.elitap.co2ampel.domain.Level
import io.github.elitap.co2ampel.domain.Quality
import io.github.elitap.co2ampel.domain.Thresholds
import io.github.elitap.co2ampel.domain.formatDayClock
import io.github.elitap.co2ampel.domain.levelFor
import io.github.elitap.co2ampel.domain.nearestIndex
import io.github.elitap.co2ampel.ui.theme.LocalCo2Colors
import io.github.elitap.co2ampel.ui.theme.levelColor
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Verlauf der Verbrauchsintensität (48 h) wie auf der Webseite: gestrichelte Ampelgrenzen, Linie, und beim
 * Antippen/Ziehen eine Markierung mit Zeit und Wert des nächsten Punkts (Standard: jüngster Punkt).
 */
@Composable
fun HistoryChart(points: List<HistoryPoint>, thresholds: Thresholds, now: Instant) {
    val colors = LocalCo2Colors.current
    val start = points.firstOrNull()?.time?.let { maxOf(it, now.minus(Duration.ofHours(48))) }
    val visible = if (start == null) emptyList() else points.filter { !it.time.isBefore(start) }
    if (visible.size < 2) {
        Text(stringResource(R.string.history_empty), color = colors.muted, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val zone = ZoneId.systemDefault()
    val t0 = visible.first().time
    val t1 = visible.last().time
    val times = remember(visible) { visible.map { it.time } }
    var selected by remember(visible) { mutableIntStateOf(visible.lastIndex) }
    val sel = visible[selected.coerceIn(0, visible.lastIndex)]
    val top = max(visible.maxOf { it.consumption }, thresholds.redAbove) * 1.08
    val span = max(1L, Duration.between(t0, t1).seconds).toFloat()
    val measurer = rememberTextMeasurer()
    val axisStyle = TextStyle(color = colors.fg, fontSize = 11.sp)
    val qualityLabel = qualityText(sel.quality)
    val label = stringResource(
        R.string.chart_point,
        formatDayClock(sel.time, zone),
        sel.consumption.roundToInt(),
    ) + if (sel.quality != Quality.MEASURED) " ($qualityLabel)" else ""
    val description = stringResource(
        R.string.chart_description,
        visible.minOf { it.consumption }.roundToInt(),
        visible.maxOf { it.consumption }.roundToInt(),
    )

    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            color = colors.fg,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(bottom = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .semantics { contentDescription = description }
                .pointerInput(visible) {
                    val left = 40.dp.toPx()
                    val right = 8.dp.toPx()
                    detectTapGestures(onPress = { selected = indexAt(it.x, size.width - left - right, left, times, span) })
                }
                .pointerInput(visible) {
                    val left = 40.dp.toPx()
                    val right = 8.dp.toPx()
                    // nur waagrechtes Ziehen abfangen: senkrecht scrollt die Seite weiter
                    detectHorizontalDragGestures(
                        onDragStart = { selected = indexAt(it.x, size.width - left - right, left, times, span) },
                    ) { change, _ ->
                        change.consume()
                        selected = indexAt(change.position.x, size.width - left - right, left, times, span)
                    }
                },
        ) {
            val left = 40.dp.toPx()
            val right = 8.dp.toPx()
            val topPad = 8.dp.toPx()
            val bottom = 22.dp.toPx()
            val w = size.width - left - right
            val h = size.height - topPad - bottom
            fun x(t: Instant) = left + Duration.between(t0, t).seconds / span * w
            fun y(v: Double) = topPad + (h * (1 - v / top)).toFloat()

            val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            for ((v, level) in listOf(thresholds.greenBelow to Level.GREEN, thresholds.redAbove to Level.RED)) {
                drawLine(levelColor(level), Offset(left, y(v)), Offset(left + w, y(v)), strokeWidth = 1.5.dp.toPx(),
                    pathEffect = dash)
                val text = measurer.measure(v.roundToInt().toString(), axisStyle)
                drawText(text, topLeft = Offset(0f, y(v) - text.size.height / 2f))
            }
            drawLine(colors.fg.copy(alpha = 0.3f), Offset(left, topPad + h), Offset(left + w, topPad + h), 1.dp.toPx())

            val path = Path()
            var prev: HistoryPoint? = null
            for (p in visible) {
                val gap = prev != null && Duration.between(prev.time, p.time) > Duration.ofMinutes(45)
                if (prev == null || gap) path.moveTo(x(p.time), y(p.consumption)) else path.lineTo(x(p.time), y(p.consumption))
                prev = p
            }
            drawPath(path, colors.line, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            val startText = measurer.measure(formatDayClock(t0, zone), axisStyle)
            val endText = measurer.measure(formatDayClock(t1, zone), axisStyle)
            drawText(startText, topLeft = Offset(left, size.height - startText.size.height))
            drawText(endText, topLeft = Offset(left + w - endText.size.width, size.height - endText.size.height))

            // Markierung des gewählten Punkts
            val px = x(sel.time)
            drawLine(colors.fg.copy(alpha = 0.5f), Offset(px, topPad), Offset(px, topPad + h), 1.dp.toPx())
            drawCircle(colors.bg, radius = 7.dp.toPx(), center = Offset(px, y(sel.consumption)))
            drawCircle(levelColor(levelFor(sel.consumption, thresholds)), radius = 5.dp.toPx(),
                center = Offset(px, y(sel.consumption)))
        }
        Text(
            stringResource(R.string.chart_hint),
            color = colors.muted,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Punkt unter der x-Position (Pixel) im Zeichenbereich der Breite [width] ab [left]. */
private fun indexAt(x: Float, width: Float, left: Float, times: List<Instant>, span: Float): Int {
    val frac = ((x - left) / width).coerceIn(0f, 1f)
    return nearestIndex(times, times.first().plusSeconds((frac * span).toLong()))
}

@Composable
fun qualityText(q: Quality): String = stringResource(
    when (q) {
        Quality.MEASURED -> R.string.quality_measured
        Quality.FORECAST -> R.string.quality_forecast
        Quality.STALE -> R.string.quality_stale
        Quality.ESTIMATED -> R.string.quality_estimated
        Quality.UNKNOWN -> R.string.quality_unknown
    },
)
