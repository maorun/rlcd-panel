package com.rlcdpanel.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rlcdpanel.phone.protocol.HelpReply
import com.rlcdpanel.phone.protocol.AckCommand
import com.rlcdpanel.phone.protocol.ChimeCommand
import com.rlcdpanel.phone.protocol.ChimeText
import com.rlcdpanel.phone.protocol.PanelConfig

/** State of the chime screen: [muted] is null until a `STATUS` read or a `MUTE` command confirms it. */
data class ChimeState(
    val isBusy: Boolean = false,
    val muted: Boolean? = null,
    /** Text of the `CHIME` line of the last `STATUS` read; null without the line. */
    val reminder: String? = null,
    /** `alerts=` and `acked=` of the last `STATUS` read; null before a read or without the fields. */
    val alertMask: Int? = null,
    val ackedMask: Int? = null,
    /** `snooze_s=` of the last `STATUS` read; null without a running snooze or without the field. */
    val snoozeSeconds: Long? = null,
    val message: String? = null,
    val isError: Boolean = false
) {
    /** True when the button `Alle bestätigen` has a use: two or more open repeatable bits. */
    val canAcknowledgeAll: Boolean
        get() = alertMask != null && AckCommand.canAcknowledgeAll(alertMask, ackedMask ?: 0)
}

@Composable
fun ChimeScreen(
    state: ChimeState,
    panelConfig: PanelConfig,
    onRead: () -> Unit,
    onMute: (Boolean) -> Unit,
    onTest: (Int) -> Unit,
    onAckAll: () -> Unit,
    onSnooze: (Int) -> Unit,
    onBack: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Spacer(modifier = Modifier.height(24.dp)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onBack) { Text("Zurück") }
                    Button(onClick = onRead, enabled = !state.isBusy) {
                        Text(if (state.isBusy) "Sende…" else "Read mute state")
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        when (state.muted) {
                            null -> "Mute: unbekannt"
                            true -> "Mute: an"
                            false -> "Mute: aus"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Switch(
                        checked = state.muted == true,
                        onCheckedChange = { onMute(it) },
                        enabled = !state.isBusy
                    )
                }
            }
            state.snoozeSeconds?.let {
                item { Text("Stumm noch ${ChimeText.snoozeRemaining(it)}", style = MaterialTheme.typography.bodyMedium) }
            }
            if (!panelConfig.canWrite) {
                item { Text(HelpReply.NEEDS_LEVEL_2, color = MaterialTheme.colorScheme.error) }
            }
            if (panelConfig.canWrite) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onSnooze(60) }, enabled = !state.isBusy) { Text("1 h stumm") }
                        OutlinedButton(onClick = { onSnooze(480) }, enabled = !state.isBusy) { Text("8 h stumm") }
                    }
                }
                item {
                    OutlinedButton(onClick = { onSnooze(0) }, enabled = !state.isBusy) { Text("Stumm beenden") }
                }
            }
            if (state.canAcknowledgeAll && panelConfig.canWrite) {
                item {
                    Button(onClick = onAckAll, enabled = !state.isBusy) { Text("Alle bestätigen") }
                }
            }
            state.reminder?.let {
                item { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            state.message?.let {
                item {
                    Text(it, color = if (state.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground)
                }
            }
            item {
                Text(
                    "Sendet MUTE, SNOOZE und BEEP über die BLE-Konsole. Das Panel braucht USB-Strom und ble_console 2.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            items(ChimeCommand.ALERT_NAMES.indices.toList(), key = { it }) { bit ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("$bit: ${ChimeCommand.alertName(bit)}")
                    OutlinedButton(onClick = { onTest(bit) }, enabled = !state.isBusy) { Text("Test") }
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}
