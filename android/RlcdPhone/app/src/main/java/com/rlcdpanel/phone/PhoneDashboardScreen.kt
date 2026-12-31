@file:OptIn(ExperimentalMaterial3Api::class)

package com.rlcdpanel.phone

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import com.rlcdpanel.phone.protocol.EventText
import com.rlcdpanel.phone.ventilation.OutdoorLocation
import com.rlcdpanel.phone.ventilation.OutdoorLocationStore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rlcdpanel.phone.protocol.AlertCausesState
import com.rlcdpanel.phone.protocol.AlertMask
import com.rlcdpanel.phone.protocol.ClimateMath
import com.rlcdpanel.phone.protocol.ComfortZone
import com.rlcdpanel.phone.protocol.SensorHealth
import com.rlcdpanel.phone.protocol.PanelConfig
import com.rlcdpanel.phone.protocol.TelemetryFrame
import com.rlcdpanel.phone.protocol.TelemetryTile
import com.rlcdpanel.phone.protocol.WallText
import com.rlcdpanel.phone.service.AlertNotification
import com.rlcdpanel.phone.ventilation.OutdoorClimate
import com.rlcdpanel.phone.ventilation.OutdoorResolver
import com.rlcdpanel.phone.ventilation.OutdoorSource
import com.rlcdpanel.phone.ventilation.VentilationAction
import com.rlcdpanel.phone.ventilation.VentilationEmpfehlung
import java.util.Locale

/** The card `Recent events` shows this many events. */
const val RECENT_EVENT_COUNT: Int = 3

/** A tile counts as stale when no packet arrived for this long. */
const val STALE_AFTER_MILLIS: Long = OutdoorResolver.MAX_FRAME_AGE_MS

internal val PhoneColors = darkColorScheme(
    primary = Color(0xFF90CAF9),
    background = Color(0xFF000000),
    surface = Color(0xFF121212),
    onSurface = Color.White
)

@Composable
fun PhoneDashboardScreen(
    snapshot: TelemetrySnapshot?,
    panelConfig: PanelConfig = PanelConfig(),
    isScanning: Boolean,
    statusMessage: String,
    nowMillis: Long,
    outdoorClimate: OutdoorClimate?,
    outdoorSource: OutdoorSource,
    focusedRoomIndex: Int,
    isVentilating: Boolean,
    ventilationDurationMinutes: Int,
    ventilationAdvice: VentilationEmpfehlung?,
    isSelfComparison: Boolean,
    showCell: Boolean = true,
    onToggleScan: () -> Unit,
    onCycleOutdoorSource: () -> Unit,
    onSelectRoomIndex: (Int) -> Unit,
    onToggleVentilation: () -> Unit,
    onOpenSensorHealth: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenWeek: () -> Unit = {},
    onOpenToday: () -> Unit = {},
    onOpenPanelPreview: () -> Unit = {},
    onOpenTail: () -> Unit = {},
    onOpenDays: () -> Unit = {},
    onOpenEvents: () -> Unit = {},
    /** Result of the last `EVENTS 3` read of the card `Recent events`. */
    recentEvents: EventLogState = EventLogState(),
    onReadRecentEvents: () -> Unit = {},
    /** Result of the last `ALERTS` read; the alarm card reads it on a tap. */
    alertCauses: AlertCausesState = AlertCausesState(),
    onReadAlertCauses: () -> Unit = {},
    onOpenSetup: () -> Unit = {},
    /** Protocol source badge of each tile index, from the last sensor health read; tile 0 is always the onboard sensor. */
    sourceBadges: Map<Int, String> = emptyMap(),
    knownSlots: Set<Int> = emptySet(),
    outdoorLocation: OutdoorLocation = OutdoorLocation(),
    showLocationDialog: Boolean = false,
    onOpenLocation: () -> Unit = {},
    onDismissLocation: () -> Unit = {},
    /** Returns an error text for a rejected input, `null` after a save. */
    onSaveLocation: (String, String, String) -> String? = { _, _, _ -> null }
) {
    MaterialTheme(colorScheme = PhoneColors) {
        if (showLocationDialog) {
            OutdoorLocationDialog(outdoorLocation, onDismissLocation, onSaveLocation)
        }
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Spacer(modifier = Modifier.height(24.dp)) }

                item {
                    StatusHeader(
                        snapshot = snapshot,
                        isScanning = isScanning,
                        statusMessage = statusMessage,
                        nowMillis = nowMillis,
                        showCell = showCell,
                        onToggleScan = onToggleScan,
                        onOpenSensorHealth = onOpenSensorHealth,
                        onOpenHistory = onOpenHistory,
                        onOpenWeek = onOpenWeek,
                        onOpenToday = onOpenToday,
                        onOpenPanelPreview = onOpenPanelPreview,
                        onOpenTail = onOpenTail,
                        onOpenDays = onOpenDays,
                        onOpenEvents = onOpenEvents,
                        onOpenSetup = onOpenSetup
                    )
                }

                if (snapshot != null && !snapshot.frame.alerts.isEmpty) {
                    val lostNames = if (snapshot.frame.alerts.contains(AlertMask.SENSOR_LOST)) {
                        AlertNotification.lostTileNames(snapshot.frame, panelConfig, knownSlots)
                    } else {
                        emptyList()
                    }
                    item {
                        AlertBadges(
                            alerts = snapshot.frame.alerts,
                            causes = alertCauses,
                            lostNames = lostNames,
                            onTap = onReadAlertCauses
                        )
                    }
                }

                item {
                    OutdoorCard(
                        outdoorClimate = outdoorClimate,
                        outdoorSource = outdoorSource,
                        onCycleOutdoorSource = onCycleOutdoorSource,
                        onOpenLocation = onOpenLocation
                    )
                }

                if (isSelfComparison) {
                    item { SelfComparisonCard() }
                } else if (ventilationAdvice != null) {
                    item {
                        VentilationCard(
                            roomName = panelConfig.tileName(focusedRoomIndex),
                            advice = ventilationAdvice,
                            isVentilating = isVentilating,
                            durationMinutes = ventilationDurationMinutes,
                            onToggleVentilation = onToggleVentilation
                        )
                    }
                } else if (isVentilating) {
                    // Keep the stop control when stale data hides the advice.
                    item {
                        VentilationStopCard(
                            roomName = panelConfig.tileName(focusedRoomIndex),
                            durationMinutes = ventilationDurationMinutes,
                            onToggleVentilation = onToggleVentilation
                        )
                    }
                }

                item {
                    RecentEventsCard(
                        state = recentEvents,
                        onRead = onReadRecentEvents,
                        onOpenEvents = onOpenEvents
                    )
                }

                if (snapshot != null) {
                    val tiles = snapshot.frame.tiles
                    val visible = AlertNotification.visibleTileIndices(snapshot.frame, panelConfig, knownSlots)
                    val stale = nowMillis - snapshot.receivedAtMillis > STALE_AFTER_MILLIS
                    val outdoorTile = WallText.outdoorTile(tiles, panelConfig)
                    items(visible) { index ->
                        ClimateCard(
                            wall = if (stale) null else WallText.format(tiles[index], index, outdoorTile, panelConfig),
                            name = panelConfig.tileName(index),
                            badge = if (index == 0) SensorHealth.badgeFor("SHTC3") else sourceBadges[index],
                            tile = tiles[index],
                            isFocused = index == focusedRoomIndex,
                            isStale = stale,
                            isLost = index != 0 && !tiles[index].isValid,
                            batteryLow = AlertNotification.isCardBatteryLow(index, snapshot.frame),
                            onClick = { onSelectRoomIndex(index) }
                        )
                    }
                } else {
                    item { EmptyCard() }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun StatusHeader(
    snapshot: TelemetrySnapshot?,
    isScanning: Boolean,
    statusMessage: String,
    nowMillis: Long,
    showCell: Boolean,
    onToggleScan: () -> Unit,
    onOpenSensorHealth: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenWeek: () -> Unit,
    onOpenToday: () -> Unit,
    onOpenPanelPreview: () -> Unit,
    onOpenTail: () -> Unit,
    onOpenDays: () -> Unit,
    onOpenEvents: () -> Unit,
    onOpenSetup: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "RLCD PANEL",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(text = statusMessage, fontSize = 13.sp, color = Color.LightGray)
            if (snapshot != null) {
                val cell = snapshot.frame.cellPercent?.let { "$it %" } ?: "--"
                val seqText = "Seq #${snapshot.frame.sequence}"
                val ageSec = ((nowMillis - snapshot.receivedAtMillis).coerceAtLeast(0L)) / 1000L
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (showCell) "Akku $cell • $seqText" else seqText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Letztes Paket vor ${ageSec}s • ${snapshot.rssi} dBm",
                    fontSize = 13.sp,
                    color = Color(0xFFB0BEC5)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onToggleScan,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isScanning) Color(0xFF1B5E20) else Color(0xFF37474F),
                    contentColor = Color.White
                )
            ) {
                Text(if (isScanning) "BLE Scan aktiv" else "BLE Scan starten")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenSensorHealth,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Sensor health")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenHistory,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Verlauf 24 h")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenWeek,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Wochenverlauf 7 Tage")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenToday,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Heute")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenPanelPreview,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Panelbild (Vorschau)")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenTail,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Neueste Logzeilen")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenDays,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Tagesverlauf")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenEvents,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Ereignisse")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onOpenSetup,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F), contentColor = Color.White)
            ) {
                Text("Sensor einrichten")
            }
        }
    }
}

@Composable
private fun AlertBadges(
    alerts: AlertMask,
    causes: AlertCausesState,
    lostNames: List<String> = emptyList(),
    onTap: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(enabled = !causes.isReading, onClick = onTap),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFB71C1C))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = "ALARM", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(
                text = alerts.names.joinToString(" • "),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFFFCDD2)
            )
            if (!causes.matches(alerts.rawValue) && lostNames.isNotEmpty()) {
                Text(text = "SENSOR LOST: ${lostNames.joinToString(", ")}", fontSize = 13.sp, color = Color.White)
            }
            val detail = causes.cardLines(alerts.rawValue)
            for (line in detail) Text(text = line, fontSize = 13.sp, color = Color.White)
        }
    }
}

@Composable
private fun OutdoorCard(
    outdoorClimate: OutdoorClimate?,
    outdoorSource: OutdoorSource,
    onCycleOutdoorSource: () -> Unit,
    onOpenLocation: () -> Unit
) {
    Card(onClick = onCycleOutdoorSource, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "AUSSENKLIMA",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF81D4FA)
                )
                Text(text = outdoorSource.displayName, fontSize = 12.sp, color = Color(0xFFFFCC80))
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (outdoorClimate != null) {
                    String.format(Locale.US, "%.1f °C • %.0f %%RH", outdoorClimate.tempC, outdoorClimate.rhPct)
                } else {
                    when (outdoorSource) {
                        is OutdoorSource.OpenMeteo -> "Wetterdaten werden geladen..."
                        is OutdoorSource.SensorSlot -> "Sensor ohne gültige Daten"
                    }
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (outdoorClimate != null) Color.White else Color.Gray
            )
            Text(text = "Tippen wechselt die Quelle", fontSize = 11.sp, color = Color.Gray)
            if (outdoorSource is OutdoorSource.OpenMeteo) {
                TextButton(onClick = onOpenLocation) { Text("Ort ändern") }
            }
        }
    }
}

@Composable
private fun OutdoorLocationDialog(
    location: OutdoorLocation,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> String?
) {
    var lat by rememberSaveable { mutableStateOf(OutdoorLocationStore.formatCoordinate(location.latitude)) }
    var lon by rememberSaveable { mutableStateOf(OutdoorLocationStore.formatCoordinate(location.longitude)) }
    var name by rememberSaveable { mutableStateOf(location.name) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ort der Außendaten") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Ortsname") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = lat,
                    onValueChange = { lat = it },
                    label = { Text("Breitengrad (-90 bis 90)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = lon,
                    onValueChange = { lon = it },
                    label = { Text("Längengrad (-180 bis 180)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                error?.let { Text(text = it, color = Color(0xFFEF9A9A), fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = { error = onSave(lat, lon, name) }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

/** Shows the newest [RECENT_EVENT_COUNT] events. The panel is read only after a tap on `Lesen`. */
@Composable
private fun RecentEventsCard(
    state: EventLogState,
    onRead: () -> Unit,
    onOpenEvents: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "LETZTE EREIGNISSE",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.LightGray
            )
            state.message?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error) }
            if (state.loaded && state.rows.isEmpty()) {
                Text("Keine Ereignisse.", fontSize = 13.sp)
            }
            for (row in state.newest(RECENT_EVENT_COUNT)) {
                Text(row.time.ifEmpty { "Zeit unbekannt" }, fontSize = 11.sp, color = Color.Gray)
                Text(
                    text = EventText.describe(row),
                    fontSize = 13.sp,
                    color = if (EventText.isAbnormal(row)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
            }
            if (state.dropped > 0) {
                Text("Ereignisse gingen verloren.", fontSize = 11.sp, color = Color.Gray)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRead) {
                    Text(if (state.isReading) "Lese…" else "Lesen")
                }
                OutlinedButton(onClick = onOpenEvents) { Text("Alle Ereignisse") }
            }
        }
    }
}

@Composable
private fun SelfComparisonCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF37474F))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "SELBSTVERGLEICH",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFB74D)
            )
            Text(
                text = "Sensor ist als Außen- und Raumklima gewählt. Wähle eine andere Quelle.",
                fontSize = 13.sp,
                color = Color.LightGray
            )
        }
    }
}

@Composable
private fun VentilationStopCard(
    roomName: String,
    durationMinutes: Int,
    onToggleVentilation: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF37474F))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "LÜFTUNG: $roomName • $durationMinutes Min",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFF59D)
            )
            Text(
                text = "Keine aktuellen Daten für eine Empfehlung.",
                fontSize = 13.sp,
                color = Color.LightGray
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onToggleVentilation,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFD32F2F),
                    contentColor = Color.White
                )
            ) {
                Text("Fenster schließen (Beenden)")
            }
        }
    }
}

@Composable
private fun VentilationCard(
    roomName: String,
    advice: VentilationEmpfehlung,
    isVentilating: Boolean,
    durationMinutes: Int,
    onToggleVentilation: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(advice.statusFarbe.hexColor))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "LÜFTUNG: $roomName",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                if (isVentilating) {
                    Text(
                        text = "$durationMinutes Min",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFF59D)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = advice.titel, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(text = advice.nachricht, fontSize = 13.sp, color = Color(0xFFECEFF1))
            Spacer(modifier = Modifier.height(8.dp))
            val buttonText = when {
                isVentilating -> "Fenster schließen (Beenden)"
                advice.aktion == VentilationAction.LUEFTUNG_STARTEN -> "Lüften starten"
                else -> "Lüften manuell starten"
            }
            Button(
                onClick = onToggleVentilation,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isVentilating) Color(0xFFD32F2F) else Color(0xFF2E7D32),
                    contentColor = Color.White
                )
            ) {
                Text(buttonText)
            }
        }
    }
}

@Composable
private fun ClimateCard(
    wall: WallText.Result? = null,
    name: String,
    badge: String? = null,
    tile: TelemetryTile,
    isFocused: Boolean,
    isStale: Boolean,
    isLost: Boolean = false,
    batteryLow: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        border = if (isFocused) BorderStroke(2.dp, Color(0xFF64B5F6)) else null
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            val tempC = tile.temperatureC
            val rhPct = tile.humidityPct
            val comfort = if (tempC != null && rhPct != null) {
                ClimateMath.comfort(tempC, rhPct)
            } else {
                ComfortZone.INVALID
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = (if (isFocused) "▶ $name" else name) + (badge?.let { " $it" } ?: ""),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isFocused) Color(0xFF90CAF9) else Color(0xFFCFD8DC),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isLost) Badge(text = "LOST", color = Color(0xFFB71C1C))
                    else if (isStale) Badge(text = "STALE", color = Color(0xFF6D4C41))
                    if (batteryLow) Badge(text = "BAT LOW", color = Color(0xFFB71C1C))
                    Badge(text = comfort.label, color = comfortColor(comfort))
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (tempC != null && rhPct != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f °C", tempC),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f %%RH", rhPct),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFF80DEEA)
                    )
                }
                val details = buildList {
                    ClimateMath.dewPointC(tempC, rhPct)?.let { add(String.format(Locale.US, "Taupunkt %.1f °C", it)) }
                    ClimateMath.heatIndexC(tempC, rhPct)?.let {
                        if (it > tempC + 0.5) add(String.format(Locale.US, "Gefühlt %.1f °C", it))
                    }
                    ClimateMath.absoluteHumidityGm3(tempC, rhPct)?.let { add(String.format(Locale.US, "AH %.1f g/m³", it)) }
                }
                if (details.isNotEmpty()) {
                    Text(text = details.joinToString(" • "), fontSize = 12.sp, color = Color(0xFF90A4AE))
                }
                if (wall != null) {
                    Text(
                        text = wall.text,
                        fontSize = 12.sp,
                        fontWeight = if (wall.warning) FontWeight.Bold else FontWeight.Normal,
                        color = if (wall.warning) Color(0xFFFF8A65) else Color(0xFF90A4AE)
                    )
                }
            } else {
                Text(text = "-- °C   -- %RH", fontSize = 20.sp, color = Color.Gray)
            }
        }
    }
}

private fun comfortColor(zone: ComfortZone): Color = when (zone) {
    ComfortZone.OK -> Color(0xFF2E7D32)
    ComfortZone.COLD, ComfortZone.DRY -> Color(0xFF0277BD)
    ComfortZone.WARM, ComfortZone.HUMID -> Color(0xFFEF6C00)
    ComfortZone.INVALID -> Color(0xFF455A64)
}

@Composable
private fun Badge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color = color, shape = RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun EmptyCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = "Warte auf BLE-Frame (0xFFFF)", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                text = "Setze ble_broadcast_enabled=1 auf dem RLCD-Panel.",
                fontSize = 12.sp,
                color = Color.LightGray
            )
        }
    }
}
