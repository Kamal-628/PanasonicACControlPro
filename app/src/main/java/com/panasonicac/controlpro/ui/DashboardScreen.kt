package com.panasonicac.controlpro.ui

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.domain.*
import kotlin.math.roundToInt

fun presetIcon(id: String): ImageVector = when (id) {
    "default" -> Icons.Rounded.Star; "sleep" -> Icons.Rounded.Bedtime; "eco" -> Icons.Rounded.Eco; "turbo" -> Icons.Rounded.Bolt
    "comfort" -> Icons.Rounded.SentimentSatisfied; "dry" -> Icons.Rounded.WaterDrop; "away" -> Icons.Rounded.FlightTakeoff
    else -> Icons.Rounded.Tune
}
private fun modeIcon(m: AcMode): ImageVector = when (m) {
    AcMode.COOL -> Icons.Rounded.AcUnit; AcMode.HEAT -> Icons.Rounded.LocalFireDepartment; AcMode.DRY -> Icons.Rounded.WaterDrop
    AcMode.FAN -> Icons.Rounded.Air; AcMode.AUTO -> Icons.Rounded.AutoMode
}

@Composable
fun DashboardScreen(onAdvanced: () -> Unit, onProfiles: () -> Unit, vm: DashboardViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val conn by vm.connection.collectAsStateWithLifecycle()
    val demo by vm.demo.collectAsStateWithLifecycle()
    val pending by vm.pendingTemp.collectAsStateWithLifecycle()
    val cmd by vm.cmd.collectAsStateWithLifecycle()
    val presets by vm.presets.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var drag by remember { mutableStateOf<Float?>(null) }

    val busy = cmd is CommandUi.Pending
    val online = conn == ConnectionStatus.CONNECTED || conn == ConnectionStatus.DEMO
    val enabled = s.power && !busy && online
    val shown = drag ?: pending ?: s.targetTemp

    ScreenColumn("Living Room", actions = { ConnectionChip(conn) { vm.refresh() } }) {
        if (demo) Banner("DEMO MODE – nothing here controls a real AC. Sign in under Settings to use your MirAIe account.", Color(0xFFFFB86B))
        else if (conn == ConnectionStatus.AUTH_REQUIRED || conn == ConnectionStatus.NOT_CONFIGURED)
            Banner("Sign-in needed. Open Settings → MirAIe account.", MaterialTheme.colorScheme.error)
        else if (!online) Banner((error ?: "Can't reach the AC cloud.") + " Commands are paused. Tap the status chip to retry.", MaterialTheme.colorScheme.error)

        TemperatureDial(shown, s.roomTemp, s.power, s.mode, Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally))
        CommandStatus(cmd, Modifier.align(Alignment.CenterHorizontally))

        TempControls(s.power, busy, online, enabled, shown,
            onPower = { vm.act(AcCommand.Power(!s.power)) }, onNudge = vm::nudge,
            onDrag = { drag = it }, onDragEnd = { drag?.let(vm::setTemp); drag = null })

        SectionCard("Mode") {
            ChipRow(AcMode.values().toList(), s.mode, { it.label }, ::modeIcon, enabled,
                itemEnabled = { it != AcMode.HEAT || AcLimits.HEAT_SUPPORTED }) { vm.act(AcCommand.Mode(it)) }
            if (!AcLimits.HEAT_SUPPORTED) Text("Heat is unavailable: CS-NU18BKY5WX is a cooling-only model.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SectionCard("Fan speed") { ChipRow(FanSpeed.values().toList(), s.fan, { it.label }, null, enabled) { vm.act(AcCommand.Fan(it)) } }
        SectionCard("Power level") { ChipRow(BoostMode.values().toList(), s.boost, { it.label }, null, enabled) { vm.act(AcCommand.Boost(it)) } }

        SectionCard("Presets") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets, key = { it.id }) { p ->
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable(enabled = !busy && online) { vm.preset(p) }) {
                        Column(Modifier.width(112.dp).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(presetIcon(p.id), null, tint = MaterialTheme.colorScheme.primary)
                            Text(p.name, style = MaterialTheme.typography.labelLarge)
                            Text(p.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                }
            }
            TextButton(onProfiles) { Text("Edit presets & profiles") }
        }
        NavRow("Airflow & features", "Swing, display, clean, nanoe", Icons.Rounded.Air, onAdvanced)
        Text(
            if (s.updatedAt == 0L) "No status received yet"
            else "Status updated " + DateUtils.getRelativeTimeSpanString(s.updatedAt, System.currentTimeMillis(), DateUtils.SECOND_IN_MILLIS),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TempControls(
    power: Boolean, busy: Boolean, online: Boolean, enabled: Boolean, shown: Float,
    onPower: () -> Unit, onNudge: (Float) -> Unit, onDrag: (Float) -> Unit, onDragEnd: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton({ onNudge(-1f) }, Modifier.size(56.dp), enabled = enabled) { Icon(Icons.Rounded.Remove, "Lower") }
        val bg by animateColorAsState(if (power) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, label = "pwr")
        FilledIconButton(onPower, Modifier.size(84.dp), enabled = !busy && online, colors = IconButtonDefaults.filledIconButtonColors(containerColor = bg)) {
            Icon(Icons.Rounded.PowerSettingsNew, "Power", Modifier.size(38.dp),
                tint = if (power) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalIconButton({ onNudge(1f) }, Modifier.size(56.dp), enabled = enabled) { Icon(Icons.Rounded.Add, "Raise") }
    }
    Slider(shown, { onDrag(it.roundToInt().toFloat()) }, enabled = enabled,
        valueRange = AcLimits.MIN_TEMP..AcLimits.MAX_TEMP, steps = (AcLimits.MAX_TEMP - AcLimits.MIN_TEMP).toInt() - 1,
        onValueChangeFinished = onDragEnd)
}

@Composable
fun NavRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipRow(
    items: List<T>, selected: T, label: (T) -> String, icon: ((T) -> ImageVector)?, enabled: Boolean,
    itemEnabled: (T) -> Boolean = { true }, onPick: (T) -> Unit
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            FilterChip(selected == item, { onPick(item) }, label = { Text(label(item)) }, enabled = enabled && itemEnabled(item),
                leadingIcon = icon?.let { f -> { Icon(f(item), null, Modifier.size(18.dp)) } })
        }
    }
}
