package com.rlcdpanel.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Card
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.rlcdpanel.watch.protocol.RejectRow
import com.rlcdpanel.watch.protocol.RejectsReply
import com.rlcdpanel.watch.protocol.SlotAdoptCommand

/** Result of one `REJECTS` read: the rows, the count of lost MACs, or a text that tells why there are none. */
data class RejectsState(
    val isReading: Boolean = false,
    val rows: List<RejectRow> = emptyList(),
    val dropped: Int = 0,
    /** True after a successful read, so an empty list shows its own text. */
    val loaded: Boolean = false,
    val message: String? = null
)

/**
 * State of the `Adopt nearest sensor` flow. [picking] is true while the slot list shows, [slot] is the picked slot (the
 * confirmation waits while it is set); [message] holds the last result text and [isError] marks a failed command.
 */
data class SlotAdoptState(
    val picking: Boolean = false,
    val slot: Int? = null,
    val isSending: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

/** Texts of the reject rows. */
object RejectsText {
    const val EMPTY = "No rejected packets"

    /** The last 5 characters of the MAC, for example `00:13`. */
    fun shortMac(mac: String): String = mac.takeLast(5)

    /** `METER FULL x2 -58 dBm`: format, reason, count and the RSSI when the panel sent one. */
    fun detail(row: RejectRow): String =
        "${row.format} ${row.reason.wire} x${row.count}" + (RejectsReply.rssiText(row.rssi)?.let { " $it" } ?: "")
}

@Composable
fun RejectsScreen(
    state: RejectsState,
    onRead: () -> Unit,
    /** True when `HELP` lists `SLOT ADOPT` and the console accepts writes; false hides the adopt chip. */
    canAdopt: Boolean = false,
    adopt: SlotAdoptState = SlotAdoptState(),
    onAskAdopt: () -> Unit = {},
    onPickAdoptSlot: (Int) -> Unit = {},
    onSendAdopt: () -> Unit = {},
    onCancelAdopt: () -> Unit = {}
) {
    val listState = rememberScalingLazyListState()
    MaterialTheme {
        Scaffold(
            timeText = { TimeText() },
            positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
        ) {
            ScalingLazyColumn(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                state = listState,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    Chip(
                        onClick = onRead,
                        enabled = !state.isReading,
                        modifier = Modifier.fillMaxWidth(0.85f),
                        colors = ChipDefaults.secondaryChipColors(),
                        label = { Text(if (state.isReading) "Lese Panel ..." else "Read rejects", fontSize = 12.sp, maxLines = 1) }
                    )
                }
                if (canAdopt) {
                    val adoptBusy = adopt.isSending || state.isReading
                    val adoptSlot = adopt.slot
                    if (adoptSlot != null) {
                        item {
                            Text(
                                SlotAdoptCommand.confirmText(adoptSlot),
                                fontSize = 10.sp,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        item {
                            Chip(
                                onClick = onSendAdopt,
                                enabled = !adoptBusy,
                                modifier = Modifier.fillMaxWidth(0.85f),
                                colors = ChipDefaults.primaryChipColors(),
                                label = { Text(if (adopt.isSending) "Sende ..." else "Senden", fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    } else if (adopt.picking) {
                        items((SlotAdoptCommand.MIN_SLOT..SlotAdoptCommand.MAX_SLOT).toList()) { slot ->
                            Chip(
                                onClick = { onPickAdoptSlot(slot) },
                                enabled = !adoptBusy,
                                modifier = Modifier.fillMaxWidth(0.85f),
                                colors = ChipDefaults.primaryChipColors(),
                                label = { Text("Slot $slot", fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    } else {
                        item {
                            Chip(
                                onClick = onAskAdopt,
                                enabled = !adoptBusy,
                                modifier = Modifier.fillMaxWidth(0.85f),
                                colors = ChipDefaults.secondaryChipColors(),
                                label = { Text(SlotAdoptCommand.BUTTON_TEXT, fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    }
                    if (adopt.picking || adoptSlot != null) {
                        item {
                            Chip(
                                onClick = onCancelAdopt,
                                enabled = !adopt.isSending,
                                modifier = Modifier.fillMaxWidth(0.85f),
                                colors = ChipDefaults.secondaryChipColors(),
                                label = { Text("Abbrechen", fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    }
                    adopt.message?.let { message ->
                        item {
                            Text(
                                text = message,
                                fontSize = 10.sp,
                                color = if (adopt.isError) Color(0xFFFF8A80) else Color(0xFFA5D6A7),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
                state.message?.let { message ->
                    item {
                        Text(
                            text = message,
                            fontSize = 10.sp,
                            color = Color(0xFFFF8A80),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
                if (!state.loaded && state.message == null) {
                    item {
                        Text(
                            "Tippe auf Read. Panel an USB, ble_console 1 oder 2.",
                            fontSize = 10.sp,
                            color = Color(0xFFB0BEC5),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
                if (state.loaded && state.rows.isEmpty() && state.dropped == 0) {
                    item { Text(RejectsText.EMPTY, fontSize = 10.sp, color = Color(0xFFB0BEC5)) }
                }
                RejectsReply.droppedText(state.dropped)?.let { text ->
                    item { Text(text, fontSize = 10.sp, color = Color(0xFFFFB74D)) }
                }
                items(state.rows) { row ->
                    Card(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(0.95f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(RejectsText.shortMac(row.mac), fontSize = 12.sp)
                            Text(RejectsText.detail(row), fontSize = 10.sp, color = Color(0xFFB0BEC5))
                            Text(row.advice, fontSize = 10.sp, color = Color(0xFFFFB74D))
                        }
                    }
                }
            }
        }
    }
}
