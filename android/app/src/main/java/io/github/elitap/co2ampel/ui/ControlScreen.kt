package io.github.elitap.co2ampel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.elitap.co2ampel.R
import io.github.elitap.co2ampel.domain.DeviceControlFormat
import io.github.elitap.co2ampel.domain.DeviceMode

/** Steuerung aller WostAnzeigen über `geraete.yaml`: Modus, Nachricht und GitHub-Schlüssel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlScreen(
    state: ControlState,
    onMode: (DeviceMode) -> Unit,
    onMessage: (String) -> Unit,
    onSave: () -> Unit,
    onReload: () -> Unit,
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
    onBack: () -> Unit,
) {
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

            Heading(R.string.control_mode)
            Column(Modifier.selectableGroup()) {
                DeviceMode.entries.forEach { mode ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = state.mode == mode, role = Role.RadioButton, onClick = { onMode(mode) })
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = state.mode == mode, onClick = null)
                        Text(stringResource(modeLabel(mode)), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }

            Heading(R.string.control_message)
            val shown = DeviceControlFormat.cleanMessage(state.message)
            OutlinedTextField(
                value = state.message,
                onValueChange = onMessage,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.control_message_hint)) },
                supportingText = {
                    Text(stringResource(R.string.control_message_count, shown.length, DeviceControlFormat.MAX_MESSAGE))
                },
                minLines = 2,
            )

            Button(
                onClick = onSave,
                enabled = !state.busy && state.hasToken && state.sha != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.control_save)) }

            statusText(state.status, state.hasToken)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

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

private fun modeLabel(mode: DeviceMode): Int = when (mode) {
    DeviceMode.PRICE -> R.string.control_mode_price
    DeviceMode.CO2 -> R.string.control_mode_co2
    DeviceMode.OFF -> R.string.control_mode_off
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
