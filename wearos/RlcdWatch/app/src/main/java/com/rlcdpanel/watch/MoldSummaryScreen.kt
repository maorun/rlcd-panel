package com.rlcdpanel.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.rlcdpanel.watch.protocol.DaysRow
import com.rlcdpanel.watch.protocol.MoldRoomSummary
import com.rlcdpanel.watch.protocol.MoldSummary
import com.rlcdpanel.watch.protocol.MonthSummary
import com.rlcdpanel.watch.protocol.YearOverview

/** Result of one `DAYS 31` read: the rooms sorted by mold hours, or a text that tells why there are none. */
data class MoldSummaryState(
    val isReading: Boolean = false,
    val rooms: List<MoldRoomSummary> = emptyList(),
    val message: String? = null,
    /** True after a reply that parsed; an empty [rooms] list then means the rows hold no sensor. */
    val hasRead: Boolean = false
)

/** Texts of the mold summary screen. */
object MoldSummaryScreenText {
    const val IDLE = "Tippe auf Lesen für die Schimmelstunden der letzten 31 Tage."
    const val EMPTY = "Keine Tagesdaten im Panel"
    const val YEAR_EMPTY = "Keine gespeicherten Tage"
    private val MONTHS = listOf("Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez")

    /** `<Mon> <range>`, or `<Mon> --` for a month without rows. */
    fun monthTitle(m: MonthSummary): String =
        if (m.isGap) "${MONTHS[m.month - 1]} ${YearOverview.EMPTY}" else "${MONTHS[m.month - 1]}  ${YearOverview.rangeText(m)}"

    /** `Schimmel <N> h  Hitze <N> h`; `--` for a missing value. */
    fun monthHours(m: MonthSummary): String =
        "Schimmel ${YearOverview.hoursText(m.moldHours)}  Hitze ${YearOverview.hoursText(m.heatHours)}"
}

@Composable
fun MoldSummaryScreen(
    state: MoldSummaryState,
    onRead: () -> Unit,
    storedRows: List<DaysRow> = emptyList(),
    sensor: Int = 0,
    sensorName: String = ""
) {
    var showYear by rememberSaveable { mutableStateOf(false) }
    var yearIndex by rememberSaveable { mutableStateOf(0) }
    val years = remember(storedRows) { YearOverview.years(storedRows) }
    val year = years.getOrNull(yearIndex.coerceIn(0, (years.size - 1).coerceAtLeast(0)))
    val months = remember(storedRows, sensor, year) { if (year == null) emptyList() else YearOverview.months(storedRows, sensor, year) }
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
                        label = { Text(if (state.isReading) "Lese DAYS ..." else "Read mold days", fontSize = 12.sp, maxLines = 1) }
                    )
                }
                item {
                    Chip(
                        onClick = { showYear = !showYear },
                        modifier = Modifier.fillMaxWidth(0.85f),
                        colors = ChipDefaults.secondaryChipColors(),
                        label = { Text(if (showYear) "Seite: Jahr" else "Seite: 31 Tage", fontSize = 12.sp, maxLines = 1) }
                    )
                }
                state.message?.let { message ->
                    item {
                        Text(
                            message,
                            fontSize = 10.sp,
                            color = Color(0xFFFF8A80),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
                if (showYear) {
                    if (year == null) {
                        item { Text(MoldSummaryScreenText.YEAR_EMPTY, fontSize = 11.sp, color = Color(0xFFB0BEC5)) }
                    } else {
                        item {
                            Chip(
                                onClick = { yearIndex = (yearIndex + 1) % years.size },
                                modifier = Modifier.fillMaxWidth(0.85f),
                                colors = ChipDefaults.secondaryChipColors(),
                                label = { Text("$sensorName $year", fontSize = 12.sp, maxLines = 1) }
                            )
                        }
                        items(months) { m ->
                            Card(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(0.95f)) {
                                Text(MoldSummaryScreenText.monthTitle(m), fontSize = 11.sp, maxLines = 1, color = Color.White)
                                Text(MoldSummaryScreenText.monthHours(m), fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                    return@ScalingLazyColumn
                }
                if (!state.hasRead && state.message == null && !state.isReading) {
                    item {
                        Text(
                            MoldSummaryScreenText.IDLE,
                            fontSize = 10.sp,
                            color = Color(0xFFB0BEC5),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }
                if (state.hasRead && state.rooms.isEmpty() && state.message == null) {
                    item { Text(MoldSummaryScreenText.EMPTY, fontSize = 11.sp, color = Color(0xFFB0BEC5)) }
                }
                items(state.rooms) { room ->
                    Card(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth(0.95f)) {
                        Text("${room.name}  ${MoldSummary.totalText(room)}", fontSize = 12.sp, maxLines = 1, color = Color.White)
                        Text("Tage mit Schimmel: ${MoldSummary.daysText(room)}", fontSize = 10.sp, maxLines = 1)
                        Text("Schlimmster Tag: ${MoldSummary.worstText(room)}", fontSize = 10.sp, maxLines = 1)
                        Text("Hitzestunden: ${MoldSummary.heatText(room)}", fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
