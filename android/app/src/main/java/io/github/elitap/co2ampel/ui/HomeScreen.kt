package io.github.elitap.co2ampel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elitap.co2ampel.R
import io.github.elitap.co2ampel.domain.Age
import io.github.elitap.co2ampel.domain.Hint
import io.github.elitap.co2ampel.domain.Level
import io.github.elitap.co2ampel.domain.Snapshot
import io.github.elitap.co2ampel.domain.Thresholds
import io.github.elitap.co2ampel.domain.ZoneReading
import io.github.elitap.co2ampel.domain.ageOf
import io.github.elitap.co2ampel.domain.biddingZoneFor
import io.github.elitap.co2ampel.domain.formatDayClock
import io.github.elitap.co2ampel.domain.formatValue
import io.github.elitap.co2ampel.domain.hintFor
import io.github.elitap.co2ampel.domain.levelFor
import io.github.elitap.co2ampel.domain.orderZones
import io.github.elitap.co2ampel.ui.theme.LocalCo2Colors
import io.github.elitap.co2ampel.ui.theme.levelColor
import io.github.elitap.co2ampel.ui.theme.onLevelColor
import java.time.Instant
import java.time.ZoneId

@Composable
fun levelText(level: Level): String = stringResource(
    when (level) {
        Level.GREEN -> R.string.level_green
        Level.YELLOW -> R.string.level_yellow
        Level.RED -> R.string.level_red
        Level.UNKNOWN -> R.string.level_unknown
    },
)

@Composable
fun ageText(age: Age): String = when (age) {
    Age.JustNow -> stringResource(R.string.age_just_now)
    is Age.Minutes -> pluralStringResource(R.plurals.age_minutes, age.n.toInt(), age.n.toInt())
    is Age.Hours -> pluralStringResource(R.plurals.age_hours, age.n.toInt(), age.n.toInt())
    is Age.Days -> pluralStringResource(R.plurals.age_days, age.n.toInt(), age.n.toInt())
}

/** Aufbau wie die Webseite: Titel, Zonenwahl, Ampelkreis mit Kacheln, Hinweise, Verlauf, Tabelle aller Zonen. */
@Composable
fun HomeScreen(
    state: UiState,
    now: Instant,
    onZones: () -> Unit,
    onSelectZone: (String) -> Unit,
    onInfo: () -> Unit,
    onControl: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = LocalCo2Colors.current
    val language = LocalConfiguration.current.locales[0].language
    val snapshot = state.latest?.snapshot
    val reading: ZoneReading? = snapshot?.readings?.get(state.zone)
    val thresholds = snapshot?.thresholds ?: Thresholds()
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // Kopfzeile
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.app_name),
                color = colors.fg,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            IconButton(onClick = onRefresh) {
                Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.action_refresh), tint = colors.fg)
            }
            IconButton(onClick = onControl) {
                Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.action_control), tint = colors.fg)
            }
            IconButton(onClick = onInfo) {
                Icon(painterResource(R.drawable.ic_info), stringResource(R.string.action_info), tint = colors.fg)
            }
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.line)

        // Zonenwahl (wie das Dropdown der Webseite)
        val zoneName = reading?.zone?.let { "${it.displayName(language)} (${it.code})" } ?: state.zone
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.card)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.action_zone), onClick = onZones)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(stringResource(R.string.label_zone), color = colors.fg, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text(zoneName, color = colors.fg, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("  ▾", color = colors.muted)
        }

        // Ampelkreis + Kacheln
        val level = levelFor(reading?.consumption, thresholds)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(vertical = 20.dp),
        ) {
            TrafficCircle(level, formatValue(reading?.consumption))
            Text(levelText(level), color = colors.fg, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            ValueCard(stringResource(R.string.consumption), formatValue(reading?.consumption),
                stringResource(R.string.consumption_short), Modifier.weight(1f))
            ValueCard(stringResource(R.string.production), formatValue(reading?.production),
                stringResource(R.string.production_short), Modifier.weight(1f))
        }
        reading?.timestamp?.let { ts ->
            Text(
                stringResource(R.string.measured_at, formatDayClock(ts, ZoneId.systemDefault()), ageText(ageOf(ts, now)),
                    qualityText(reading.quality)),
                color = colors.muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 10.dp),
            )
        }

        val hints = buildList {
            when (hintFor(reading, now)) {
                Hint.UNKNOWN -> add(R.string.hint_unknown)
                Hint.STALE -> add(R.string.hint_stale)
                Hint.ESTIMATED -> add(R.string.hint_estimated)
                Hint.FORECAST -> add(R.string.hint_forecast)
                Hint.NONE -> Unit
            }
            if (state.latest != null && !state.latest.fromNetwork) add(R.string.hint_offline)
            if (state.latest == null && state.error) add(R.string.hint_error)
        }
        hints.forEach { HintBox(stringResource(it)) }

        SectionTitle(stringResource(R.string.price_title))
        PriceSection(biddingZoneFor(state.zone), state.prices, state.pricesLoading, now, state.nightRest,
            state.waitCt, state.redCt)

        SectionTitle(stringResource(R.string.history_title))
        HistoryChart(points = state.history?.points.orEmpty(), thresholds = thresholds, now = now)

        if (snapshot != null) {
            SectionTitle(stringResource(R.string.all_zones))
            ZoneTable(snapshot, state.zone, language, onSelectZone)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = LocalCo2Colors.current.fg,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .padding(top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun TrafficCircle(level: Level, value: String?) {
    val unit = stringResource(R.string.unit)
    val shown = value ?: stringResource(R.string.value_missing)
    val description = "$shown $unit, ${levelText(level)}"
    Box(
        modifier = Modifier
            .size(170.dp)
            .background(levelColor(level), CircleShape)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(shown, color = onLevelColor(level), fontSize = 52.sp, fontWeight = FontWeight.Bold)
            Text(unit, color = onLevelColor(level), fontSize = 14.sp)
        }
    }
}

/** Kachel wie auf der Webseite; beide Kacheln gleich breit und gleich hoch (IntrinsicSize.Min der Zeile). */
@Composable
private fun ValueCard(label: String, value: String?, note: String, modifier: Modifier = Modifier) {
    val colors = LocalCo2Colors.current
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, color = colors.fg)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value ?: stringResource(R.string.value_missing), color = colors.fg, fontSize = 22.sp,
                fontWeight = FontWeight.Bold)
            Text(" " + stringResource(R.string.unit_short), color = colors.muted, fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(note, color = colors.muted, fontSize = 14.sp)
    }
}

@Composable
private fun HintBox(text: String) {
    val colors = LocalCo2Colors.current
    Row(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.card),
    ) {
        Box(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(colors.hintBar),
        )
        Text(text, color = colors.fg, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/** Tabelle "Alle Länder" wie auf der Webseite; Tippen wählt die Zone. */
@Composable
private fun ZoneTable(snapshot: Snapshot, selected: String, language: String, onSelect: (String) -> Unit) {
    val colors = LocalCo2Colors.current
    val zone = ZoneId.systemDefault()
    Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        TableCell(stringResource(R.string.col_zone), 1f, bold = true)
        TableCell(stringResource(R.string.consumption), 0.55f, bold = true)
        TableCell(stringResource(R.string.col_time), 0.5f, bold = true)
    }
    HorizontalDivider(color = colors.muted.copy(alpha = 0.3f))
    for (oz in orderZones(snapshot.zones, language)) {
        val r = snapshot.readings[oz.zone.code] ?: continue
        val level = levelFor(r.consumption, snapshot.thresholds)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .background(if (oz.zone.code == selected) colors.card else colors.bg)
                .clickable(role = Role.Button) { onSelect(oz.zone.code) }
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            TableCell((if (oz.isSubZone) "   – " else "") + "${oz.zone.displayName(language)} (${oz.zone.code})", 1f)
            Row(Modifier.weight(0.55f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(11.dp).background(levelColor(level), CircleShape))
                Text(" " + (formatValue(r.consumption) ?: stringResource(R.string.value_missing)), color = colors.fg,
                    fontSize = 14.sp)
            }
            TableCell(r.timestamp?.let { formatDayClock(it, zone) } ?: "–", 0.5f)
        }
        HorizontalDivider(color = colors.muted.copy(alpha = 0.2f))
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TableCell(text: String, weight: Float, bold: Boolean = false) {
    Text(
        text,
        color = LocalCo2Colors.current.fg,
        fontSize = 14.sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(weight),
    )
}
