package com.rlcdpanel.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.rlcdpanel.watch.protocol.BatteryCalCommand
import com.rlcdpanel.watch.protocol.BatteryCalReply
import com.rlcdpanel.watch.protocol.BatteryCalText
import com.rlcdpanel.watch.protocol.CalibrationAgeRow
import com.rlcdpanel.watch.protocol.CalibrationReply
import com.rlcdpanel.watch.protocol.CalibrationText

/** State of the `CALIB` screen: the picked reference, the reply and the last message. */
data class CalibrationState(
    val reference: Int = 0,
    val isReading: Boolean = false,
    val isApplying: Boolean = false,
    val reply: CalibrationReply? = null,
    val message: String? = null,
    val isError: Boolean = false,
    val isReadingAge: Boolean = false,
    /** Rows of the last `CALIB AGE` reply, null before the first read. */
    val age: List<CalibrationAgeRow>? = null,
    val ageError: String? = null,
    val isReadingBattery: Boolean = false,
    /** Reply of the last `BATTERY CAL <mV>`, null before the first read. */
    val batteryCal: BatteryCalReply? = null
)

/** Picker of the multimeter voltage: 10 mV steps inside the firmware range. */
object BatteryVoltagePicker {
    const val STEP = 10
    const val DEFAULT = 3700
    const val HINT = "Auf Akku kalibrieren, nicht am USB-Netzteil."

    fun step(current: Int, delta: Int): Int = (current + delta).coerceIn(BatteryCalCommand.RANGE.first, BatteryCalCommand.RANGE.last)
}

@Composable
fun CalibrationScreen(
    state: CalibrationState,
    /** Picker entries: sensor number and name, see [CalibrationText.picker]. */
    picker: List<Pair<Int, String>>,
    onPick: (Int) -> Unit,
    onRead: () -> Unit,
    onApply: () -> Unit,
    onReadAge: () -> Unit,
    batteryMv: Int = BatteryVoltagePicker.DEFAULT,
    onBatteryMv: (Int) -> Unit = {},
    onReadBattery: () -> Unit = {},
    onApplyBattery: () -> Unit = {},
    /** Config values of the panel: the apply chip shows only for a proposal that differs from the active value. */
    batteryChanged: (BatteryCalReply) -> Boolean = { true },
    /** Name of sensor 0 to 10 for a row without a configured name. */
    ageName: (Int) -> String,
    /** `calib_max_age_d`: rows above it get the warning; 0 is off. */
    ageLimitDays: Int = CalibrationAgeRow.WARN_ABOVE_DAYS
) {
    val busy = state.isReading || state.isApplying || state.isReadingAge || state.isReadingBattery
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
                item { Text("Referenz wählen", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
                for ((n, name) in picker) {
                    item {
                        Chip(
                            onClick = { onPick(n) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(0.85f),
                            colors = if (state.reference == n) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
                            label = { Text(name, fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                }
                item {
                    Chip(
                        onClick = onRead,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(0.85f),
                        colors = ChipDefaults.secondaryChipColors(),
                        label = { Text(if (state.isReading) "Lese Panel ..." else "Vergleichen", fontSize = 12.sp, maxLines = 1) }
                    )
                }
                item {
                    Chip(
                        onClick = onReadAge,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(0.85f),
                        colors = ChipDefaults.secondaryChipColors(),
                        label = { Text(if (state.isReadingAge) "Lese Alter ..." else "Calibration age", fontSize = 12.sp, maxLines = 1) }
                    )
                }
                item { Text("Akkuspannung (Multimeter)", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
                item { Text("$batteryMv mV", fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center) }
                for ((label, delta) in listOf("+10 mV" to BatteryVoltagePicker.STEP, "-10 mV" to -BatteryVoltagePicker.STEP, "+100 mV" to 10 * BatteryVoltagePicker.STEP, "-100 mV" to -10 * BatteryVoltagePicker.STEP)) {
                    item {
                        Chip(
                            onClick = { onBatteryMv(BatteryVoltagePicker.step(batteryMv, delta)) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(0.85f),
                            colors = ChipDefaults.secondaryChipColors(),
                            label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                }
                item {
                    Chip(
                        onClick = onReadBattery,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(0.85f),
                        colors = ChipDefaults.secondaryChipColors(),
                        label = { Text(if (state.isReadingBattery) "Lese Akku ..." else "Akku vergleichen", fontSize = 12.sp, maxLines = 1) }
                    )
                }
                item {
                    Text(BatteryVoltagePicker.HINT, fontSize = 10.sp, color = Color(0xFFB0BEC5), textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp))
                }
                state.batteryCal?.let { r ->
                    item {
                        Text(BatteryCalText.values(r), fontSize = 10.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp))
                    }
                    item {
                        Text(BatteryCalText.proposal(r), fontSize = 10.sp, color = Color(0xFF80CBC4), textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp))
                    }
                    if (!batteryChanged(r)) {
                        item {
                            Text("Offset bereits aktiv", fontSize = 10.sp, color = Color(0xFFB0BEC5), textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp))
                        }
                    } else item {
                        Chip(
                            onClick = onApplyBattery,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(0.85f),
                            colors = ChipDefaults.primaryChipColors(),
                            label = { Text(if (state.isApplying) "Sende ..." else "Offset übernehmen", fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                }
                state.ageError?.let { error ->
                    item {
                        Text(error, fontSize = 10.sp, color = Color(0xFFFF8A80), textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp))
                    }
                }
                state.age?.let { rows ->
                    for (row in rows) {
                        item {
                            Text(
                                CalibrationText.ageLine(row, ageName(row.sensor), ageLimitDays),
                                fontSize = 10.sp,
                                color = if (row.isOld(ageLimitDays)) Color(0xFFFF8A80) else Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
                state.message?.let { message ->
                    item {
                        Text(
                            message,
                            fontSize = 10.sp,
                            color = if (state.isError) Color(0xFFFF8A80) else Color(0xFF80CBC4),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
                state.reply?.let { reply ->
                    item { Text(CalibrationText.reference(reply), fontSize = 11.sp, textAlign = TextAlign.Center) }
                    for (row in CalibrationText.rows(reply)) {
                        item {
                            Text(
                                CalibrationText.line(row),
                                fontSize = 10.sp,
                                color = if (row.tempDiff == "--") Color(0xFFFFB74D) else Color.White,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                    reply.usb?.let { usb ->
                        item {
                            Text(
                                CalibrationText.usb(usb),
                                fontSize = 10.sp,
                                color = Color(0xFFB0BEC5),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                    if (reply.proposals.isNotEmpty()) {
                        item {
                            Text(
                                reply.proposals.joinToString("\n") { "${it.key}=${it.value}" },
                                fontSize = 10.sp,
                                color = Color(0xFF80CBC4),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                        item {
                            Chip(
                                onClick = onApply,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(0.85f),
                                colors = ChipDefaults.primaryChipColors(),
                                label = { Text(if (state.isApplying) "Sende ..." else "Übernehmen", fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                    }
                }
                if (state.reply == null && state.message == null && !state.isReading) {
                    item {
                        Text(
                            "Wähle den Referenz-Sensor und tippe auf Vergleichen. Übernehmen braucht ble_console 2.",
                            fontSize = 10.sp,
                            color = Color(0xFFB0BEC5),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
            }
        }
    }
}
