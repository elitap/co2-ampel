package io.github.elitap.co2ampel.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.elitap.co2ampel.R
import io.github.elitap.co2ampel.domain.DeviceControl
import io.github.elitap.co2ampel.domain.DeviceControlFormat
import io.github.elitap.co2ampel.domain.LedMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** Steuerung aller WostAnzeigen über `geraete.yaml`: Seiten, Nachricht, LED, Nachtruhe und Preise. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlScreen(
    state: ControlState,
    onChange: (DeviceControl) -> Unit,
    onSave: () -> Unit,
    onReload: () -> Unit,
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
    onBack: () -> Unit,
) {
    val c = state.control
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.control_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = onReload, enabled = !state.busy) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = stringResource(R.string.action_refresh))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.control_intro), style = MaterialTheme.typography.bodyMedium)

            // --- Anzeige ---------------------------------------------------------------
            Heading(R.string.control_pages)
            CheckRow(R.string.control_page_price, c.showPrice) { onChange(c.copy(showPrice = it)) }
            CheckRow(R.string.control_page_co2, c.showCo2) { onChange(c.copy(showCo2 = it)) }
            CheckRow(R.string.control_page_forecast, c.showForecast) { onChange(c.copy(showForecast = it)) }
            Hint(
                if (!c.showPrice && !c.showCo2 && !c.showForecast && c.message.isBlank()) R.string.control_pages_off
                else R.string.control_pages_help,
            )
            Text(stringResource(R.string.control_interval, c.interval))
            Slider(
                value = c.interval.toFloat(),
                onValueChange = { onChange(c.copy(interval = it.roundToInt())) },
                valueRange = 1f..15f,
                steps = 13,
            )
            Text(stringResource(R.string.control_zone))
            val zoneOptions = buildList {
                add("")
                addAll(DeviceControlFormat.ZONES)
                if (c.zone.isNotBlank() && c.zone !in DeviceControlFormat.ZONES) add(c.zone)
            }
            Choice(
                options = zoneOptions,
                selected = c.zone,
                label = { zoneLabel(it) },
                onSelect = { onChange(c.copy(zone = it)) },
            )

            // --- Nachricht -------------------------------------------------------------
            Heading(R.string.control_message)
            val shown = DeviceControlFormat.cleanMessage(c.message)
            OutlinedTextField(
                value = c.message,
                onValueChange = { onChange(c.copy(message = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.control_message_hint)) },
                supportingText = {
                    Text(
                        stringResource(
                            R.string.control_message_count,
                            DeviceControlFormat.byteLength(shown),
                            DeviceControlFormat.MAX_MESSAGE,
                        ),
                    )
                },
                minLines = 2,
            )
            UntilRow(c, onChange)

            // --- LED -------------------------------------------------------------------
            Heading(R.string.control_led)
            Choice(
                options = LedMode.entries.toList(),
                selected = c.led,
                label = { stringResource(ledLabel(it)) },
                onSelect = { onChange(c.copy(led = it)) },
            )
            if (c.led != LedMode.OFF) {
                Text(stringResource(R.string.control_led_brightness, c.ledBrightness))
                Slider(
                    value = c.ledBrightness.toFloat(),
                    onValueChange = { onChange(c.copy(ledBrightness = (it / 5f).roundToInt() * 5)) },
                    valueRange = 0f..100f,
                    steps = 19,
                )
            }

            // --- Nachtruhe -------------------------------------------------------------
            Heading(R.string.control_night)
            SwitchRow(R.string.control_night_on, c.nightEnabled) { onChange(c.copy(nightEnabled = it)) }
            if (c.nightEnabled) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.control_night_from))
                    Choice(
                        options = (0 until 24).map { it * 60 },
                        selected = c.nightFrom,
                        label = { "%02d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) },
                        onSelect = { onChange(c.copy(nightFrom = it)) },
                        fill = false,
                    )
                    Text(stringResource(R.string.control_night_to))
                    Choice(
                        options = (0 until 24).map { it * 60 },
                        selected = c.nightTo,
                        label = { "%02d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) },
                        onSelect = { onChange(c.copy(nightTo = it)) },
                        fill = false,
                    )
                }
            }

            // --- Preis -----------------------------------------------------------------
            Heading(R.string.control_price)
            val ownLimits = c.priceCheap != null || c.priceExpensive != null
            SwitchRow(R.string.control_price_own, ownLimits) { on ->
                onChange(
                    if (on) c.copy(priceCheap = c.priceCheap ?: 10.0, priceExpensive = c.priceExpensive ?: 25.0)
                    else c.copy(priceCheap = null, priceExpensive = null),
                )
            }
            if (ownLimits) {
                NumberField(R.string.control_price_cheap, c.priceCheap) { onChange(c.copy(priceCheap = it)) }
                NumberField(R.string.control_price_expensive, c.priceExpensive) { onChange(c.copy(priceExpensive = it)) }
            } else {
                NumberField(R.string.control_wait_from, c.waitFrom) { onChange(c.copy(waitFrom = it ?: 2.0)) }
                NumberField(R.string.control_red_from, c.redFrom) { onChange(c.copy(redFrom = it ?: 5.0)) }
                Hint(R.string.control_price_auto)
            }
            NumberField(R.string.control_surcharge, c.surcharge) { onChange(c.copy(surcharge = it ?: 0.0)) }
            Hint(R.string.control_surcharge_help)

            Button(
                onClick = onSave,
                enabled = !state.busy && state.hasToken && state.sha != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.control_save)) }

            statusText(state.status, state.hasToken)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

            // --- Schlüssel -------------------------------------------------------------
            Heading(R.string.control_token)
            if (state.hasToken) {
                Text(stringResource(R.string.control_token_set), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onClearToken, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.control_token_clear))
                }
            } else {
                var token by remember { mutableStateOf("") }
                Text(stringResource(R.string.control_token_help), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it.trim() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.control_token_hint)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                Button(
                    onClick = {
                        onSaveToken(token)
                        token = ""
                    },
                    enabled = token.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.control_token_save)) }
            }
        }
    }
}

/** Ablaufzeit der Nachricht: Schalter plus Datum und Uhrzeit über die System-Dialoge. */
@Composable
private fun UntilRow(c: DeviceControl, onChange: (DeviceControl) -> Unit) {
    val context = LocalContext.current
    val iso = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
    val until = DeviceControlFormat.untilOf(c.messageUntil)?.let { runCatching { LocalDateTime.parse(it, iso) }.getOrNull() }
    SwitchRow(R.string.control_message_until, until != null) { on ->
        val next = LocalDate.now().plusDays(1).atTime(LocalTime.of(0, 0))
        onChange(c.copy(messageUntil = if (on) next.format(iso) else ""))
    }
    if (until != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                DatePickerDialog(context, { _, y, m, d ->
                    onChange(c.copy(messageUntil = until.withYear(y).withMonth(m + 1).withDayOfMonth(d).format(iso)))
                }, until.year, until.monthValue - 1, until.dayOfMonth).show()
            }) { Text(until.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))) }
            OutlinedButton(onClick = {
                TimePickerDialog(context, { _, h, min ->
                    onChange(c.copy(messageUntil = until.withHour(h).withMinute(min).format(iso)))
                }, until.hour, until.minute, true).show()
            }) { Text("%02d:%02d".format(java.util.Locale.ROOT, until.hour, until.minute)) }
        }
    }
}

/** Auswahlfeld: Knopf mit dem aktuellen Wert, darunter eine Liste. */
@Composable
private fun <T> Choice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    fill: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = if (fill) Modifier.fillMaxWidth() else Modifier,
        ) { Text(label(selected) + "  ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = {
                        onSelect(option)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun CheckRow(text: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(stringResource(text), modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun SwitchRow(text: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    ) {
        Text(stringResource(text), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Zahlenfeld in ct/kWh. Behält die Eingabe, solange sie dieselbe Zahl ergibt (z. B. "12," beim Tippen). */
@Composable
private fun NumberField(label: Int, value: Double?, onValue: (Double?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value?.let(::fmt) ?: "") }
    LaunchedEffect(value) {
        if (parse(text) != value) text = value?.let(::fmt) ?: ""
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onValue(parse(it))
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

private fun parse(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

private fun fmt(d: Double): String = if (d == Math.rint(d)) d.toLong().toString() else d.toString()

@Composable
private fun Hint(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Heading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier
            .padding(top = 8.dp)
            .semantics { heading() },
    )
}

@Composable
private fun zoneLabel(zone: String): String = when (zone) {
    "" -> stringResource(R.string.control_zone_default)
    "AT" -> stringResource(R.string.control_zone_at)
    "DE" -> stringResource(R.string.control_zone_de)
    "CH" -> stringResource(R.string.control_zone_ch)
    "IT-NORD" -> stringResource(R.string.control_zone_it_nord)
    else -> zone
}

private fun ledLabel(mode: LedMode): Int = when (mode) {
    LedMode.AUTO -> R.string.control_led_auto
    LedMode.GREEN -> R.string.control_led_green
    LedMode.YELLOW -> R.string.control_led_yellow
    LedMode.RED -> R.string.control_led_red
    LedMode.OFF -> R.string.control_led_off
}

@Composable
private fun statusText(status: ControlStatus, hasToken: Boolean): String? = when (status) {
    ControlStatus.NONE -> null
    ControlStatus.LOADED -> if (hasToken) null else stringResource(R.string.control_need_token)
    ControlStatus.SAVED -> stringResource(R.string.control_saved)
    ControlStatus.BAD_TOKEN -> stringResource(R.string.control_bad_token)
    ControlStatus.NO_RIGHTS -> stringResource(R.string.control_no_rights)
    ControlStatus.CONFLICT -> stringResource(R.string.control_conflict)
    ControlStatus.FAILED -> stringResource(R.string.control_failed)
}
