@file:OptIn(ExperimentalMaterial3Api::class)

package com.panasonicac.controlpro.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.data.db.RuleEntity
import com.panasonicac.controlpro.domain.*
import kotlin.math.roundToInt

@Composable
fun AutomationScreen(vm: AutomationViewModel = hiltViewModel(), onHistory: () -> Unit) {
    val rules by vm.ruleList.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val sleepEnds by vm.sleepEndsAt.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var addRule by remember { mutableStateOf(false) }
    var wake by remember { mutableStateOf(false) }

    ScreenColumn("Automation") {
        // ---- Sleep timer ----
        SectionCard("Sleep timer") {
            var hours by remember { mutableFloatStateOf(8f) }
            var temp by remember { mutableFloatStateOf(25f) }
            var raise by remember { mutableIntStateOf(2) }
            val active = sleepEnds > System.currentTimeMillis()
            if (active) {
                Text("Running until " + DateFormat.getTimeFormat(ctx).format(sleepEnds) + ". Then the AC switches off.")
                OutlinedButton({ vm.cancelSleep() }) { Text("Cancel sleep timer") }
            } else {
                Text("Duration ${hours.toInt()} h"); Slider(hours, { hours = it.roundToInt().toFloat() }, valueRange = 1f..10f, steps = 8)
                Text("Start temperature ${temp.toInt()}°C"); Slider(temp, { temp = it.roundToInt().toFloat() }, valueRange = AcLimits.MIN_TEMP..AcLimits.MAX_TEMP, steps = 13)
                Text("Raise by 1°C, how many times during the night?")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..3).forEach { n -> FilterChip(raise == n, { raise = n }, label = { Text("$n") }) }
                }
                Button({ vm.startSleep(SleepConfig((hours * 60).toInt(), temp, raise)) }, Modifier.fillMaxWidth()) { Text("Start sleep timer") }
                Text("Starts now: Cool, quiet fan. Needs internet for each step.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // ---- Wake-up + Away ----
        SectionCard("Wake-up & Away") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ wake = true }) { Text("Add wake-up schedule") }
                OutlinedButton({ vm.away() }) { Text("Away mode now") }
            }
            Text("Wake-up creates a daily schedule you can edit under Schedules. Away applies 28°C, low fan, Eco.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // ---- Rules ----
        SectionCard("Rules") {
            if (rules.isEmpty()) Text("No rules yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            rules.forEach { r ->
                val type = runCatching { RuleType.valueOf(r.type) }.getOrNull()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(type?.label ?: r.type, style = MaterialTheme.typography.titleSmall)
                        Text("A=${r.paramA}  B=${r.paramB}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(r.enabled, { vm.saveRule(r.copy(enabled = it)) })
                    IconButton({ vm.deleteRule(r) }) { Icon(Icons.Rounded.Delete, "Delete") }
                }
            }
            FilledTonalButton({ addRule = true }) { Icon(Icons.Rounded.Add, null); Text("Add rule") }
            Text("Rules are checked whenever new AC status arrives, plus a 15-minute background check while any rule is on. " +
                "Each rule waits 1 hour before firing again. Temperature rules only work if your AC reports room temperature.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // ---- History ----
        SectionCard("Automation history") {
            if (history.isEmpty()) Text("Nothing has fired yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            history.take(5).forEach {
                Text(DateFormat.format("d MMM HH:mm", it.ts).toString() + "  " + it.message, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onHistory) { Text("All logs & diagnostics") }
        }
    }

    if (addRule) RuleDialog({ addRule = false }) { vm.saveRule(it); addRule = false }
    if (wake) {
        val tp = rememberTimePickerState(7, 0, true)
        AlertDialog({ wake = false }, title = { Text("Wake-up time") }, text = { TimePicker(tp) },
            confirmButton = { TextButton({ vm.createWakeUp(tp.hour, tp.minute, 25f); wake = false }) { Text("Create") } },
            dismissButton = { TextButton({ wake = false }) { Text("Cancel") } })
    }
}

@Composable
private fun RuleDialog(onDismiss: () -> Unit, onSave: (RuleEntity) -> Unit) {
    var type by remember { mutableStateOf(RuleType.TEMP_ON) }
    var a by remember { mutableStateOf("30") }
    var b by remember { mutableStateOf("25") }
    AlertDialog(onDismiss, title = { Text("New rule") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RuleType.values().forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t.label) }) }
                Text(type.help, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(a, { a = it }, label = { Text("A") }, singleLine = true)
                OutlinedTextField(b, { b = it }, label = { Text("B") }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ onSave(RuleEntity(type = type.name, paramA = a.toIntOrNull() ?: 30, paramB = b.toIntOrNull() ?: 25)) }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
