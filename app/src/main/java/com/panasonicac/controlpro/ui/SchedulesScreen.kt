@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.panasonicac.controlpro.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.data.db.ScheduleEntity
import com.panasonicac.controlpro.domain.*
import kotlin.math.roundToInt

@Composable
fun SchedulesScreen(vm: SchedulesViewModel = hiltViewModel()) {
    val list by vm.schedules.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ScheduleEntity?>(null) }
    ScreenColumn("Schedules", actions = {
        FilledTonalButton({ editing = ScheduleEntity(name = "", hour = 22, minute = 0, daysMask = Days.ALL, commands = "") }) {
            Icon(Icons.Rounded.Add, null); Text("New")
        }
    }) {
        val st by vm.settings.collectAsStateWithLifecycle()
        val cmd by vm.cmd.collectAsStateWithLifecycle()
        val demo by vm.demo.collectAsStateWithLifecycle()
        TimersCard(st.timerOffAt, st.timerOnAt, cmd, demo) { off, on -> vm.setTimers(off, on) }
        Text("Recurring schedules (run by this phone)", style = MaterialTheme.typography.titleMedium)
        Banner("LOCAL schedules: Android WorkManager fires them from this phone. Timing can slip by a few minutes and the phone needs internet at that moment. " +
            "They follow the phone's current time zone and are re-planned automatically if it changes.", MaterialTheme.colorScheme.primary)
        if (list.isEmpty()) Text("No schedules yet. Tap New.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        list.forEach { s ->
            SectionCard(modifier = Modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("%02d:%02d".format(s.hour, s.minute), style = MaterialTheme.typography.headlineSmall)
                        Text(s.name.ifBlank { "Schedule" } + " · " + if (s.oneTime) "Once" else Days.label(s.daysMask), style = MaterialTheme.typography.bodyMedium)
                        Text(AcCommand.decodeAll(s.commands).joinToString(" · ") { it.describe() },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(s.enabled, { vm.save(s.copy(enabled = it)) })
                }
                Row {
                    TextButton({ editing = s }) { Text("Edit") }
                    TextButton({ vm.delete(s) }) { Icon(Icons.Rounded.Delete, null); Text("Delete") }
                }
            }
        }
    }
    editing?.let { e -> ScheduleEditor(e, { editing = null }) { vm.save(it); editing = null } }
}

@Composable
private fun ScheduleEditor(initial: ScheduleEntity, onDismiss: () -> Unit, onSave: (ScheduleEntity) -> Unit) {
    val cmds = remember { AcCommand.decodeAll(initial.commands) }
    var name by remember { mutableStateOf(initial.name) }
    var mask by remember { mutableIntStateOf(initial.daysMask) }
    var once by remember { mutableStateOf(initial.oneTime) }
    var on by remember { mutableStateOf(cmds.filterIsInstance<AcCommand.Power>().firstOrNull()?.on ?: true) }
    var temp by remember { mutableFloatStateOf(cmds.filterIsInstance<AcCommand.Temperature>().firstOrNull()?.celsius ?: 25f) }
    var mode by remember { mutableStateOf(cmds.filterIsInstance<AcCommand.Mode>().firstOrNull()?.mode ?: AcMode.COOL) }
    var fan by remember { mutableStateOf(cmds.filterIsInstance<AcCommand.Fan>().firstOrNull()?.speed ?: FanSpeed.AUTO) }
    val tp = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (initial.id == 0L) "New schedule" else "Edit schedule", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(tp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!once, { once = false }, label = { Text("Repeats") }); FilterChip(once, { once = true; mask = Days.ALL }, label = { Text("Once") })
            }
            if (!once) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip({ mask = Days.ALL }, { Text("Daily") }); AssistChip({ mask = Days.WEEKDAYS }, { Text("Weekdays") }); AssistChip({ mask = Days.WEEKENDS }, { Text("Weekends") })
            }
            if (!once) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Days.names().forEachIndexed { i, d -> FilterChip(mask and (1 shl i) != 0, { mask = mask xor (1 shl i) }, label = { Text(d) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Action", Modifier.weight(1f)); FilterChip(on, { on = true }, label = { Text("Turn ON") }); Spacer(Modifier.width(8.dp))
                FilterChip(!on, { on = false }, label = { Text("Turn OFF") })
            }
            if (on) {
                Text("Temperature ${temp.toInt()}°C")
                Slider(temp, { temp = it.roundToInt().toFloat() }, valueRange = AcLimits.MIN_TEMP..AcLimits.MAX_TEMP, steps = 13)
                ChipRow(availableModes(), mode, { it.label }, null, true) { mode = it }
                ChipRow(FanSpeed.values().toList(), fan, { it.label }, null, true) { fan = it }
            }
            Button(onClick = {
                val c = if (on) listOf(AcCommand.Power(true), AcCommand.Mode(mode), AcCommand.Temperature(temp), AcCommand.Fan(fan)) else listOf(AcCommand.Power(false))
                onSave(initial.copy(name = name.trim(), hour = tp.hour, minute = tp.minute, daysMask = mask, oneTime = once, enabled = true, commands = AcCommand.encodeAll(c)))
            }, enabled = mask != 0, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            Spacer(Modifier.height(24.dp))
        }
    }
}


/** One-shot ON/OFF timers sent to the AC through MirAIe (the "actm" command). */
@Composable
private fun TimersCard(offAt: Long, onAt: Long, cmd: CommandUi, demo: Boolean, set: (Int?, Int?) -> Unit) {
    var offMin by remember { mutableFloatStateOf(120f) }
    var onMin by remember { mutableFloatStateOf(60f) }
    val now = System.currentTimeMillis()
    fun left(at: Long) = if (at > now) "in ${(at - now) / 60_000 / 60}h ${(at - now) / 60_000 % 60}m" else "not set"
    SectionCard("AC timers (cloud, one-shot)") {
        if (demo) Banner("Demo mode: timers are simulated.", androidx.compose.ui.graphics.Color(0xFFFFB86B))
        Text("Sent to the AC through MirAIe and held there, so they do not depend on this phone. Fires once. " +
            "MirAIe's status field for timers is undocumented, so this app cannot read them back – “set” below is our own record of what was sent.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Switch OFF ${left(offAt)}", style = MaterialTheme.typography.titleSmall)
        Text("After ${offMin.toInt() / 60}h ${offMin.toInt() % 60}m")
        Slider(offMin, { offMin = (it / 15).roundToInt() * 15f }, valueRange = 15f..720f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ set(offMin.toInt(), null) }, enabled = cmd !is CommandUi.Pending) { Text("Set OFF timer") }
            if (offAt > now) OutlinedButton({ set(0, null) }) { Text("Cancel") }
        }
        HorizontalDivider()
        Text("Switch ON ${left(onAt)}", style = MaterialTheme.typography.titleSmall)
        Text("After ${onMin.toInt() / 60}h ${onMin.toInt() % 60}m")
        Slider(onMin, { onMin = (it / 15).roundToInt() * 15f }, valueRange = 15f..720f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ set(null, onMin.toInt()) }, enabled = cmd !is CommandUi.Pending) { Text("Set ON timer") }
            if (onAt > now) OutlinedButton({ set(null, 0) }) { Text("Cancel") }
        }
        CommandStatus(cmd)
    }
}
