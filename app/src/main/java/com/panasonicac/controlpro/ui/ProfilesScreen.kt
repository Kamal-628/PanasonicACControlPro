@file:OptIn(ExperimentalMaterial3Api::class)

package com.panasonicac.controlpro.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.domain.*
import kotlin.math.roundToInt

@Composable
fun ProfilesScreen(onBack: () -> Unit, vm: ProfilesViewModel = hiltViewModel()) {
    val list by vm.presets.collectAsStateWithLifecycle()
    val cmd by vm.cmd.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Pair<Preset?, Boolean>?>(null) } // (preset, isNew)
    ScreenColumn("Presets & profiles", actions = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }) {
        CommandStatus(cmd)
        Text("Applying a profile sends: power on → mode → power level → temperature → fan → louvres → display, one step at a time. " +
            "Louvre and display steps are skipped if your AC does not report them.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton({ editing = null to true }) { Icon(Icons.Rounded.Add, null); Text("New profile") }
        list.forEach { p ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(presetIcon(p.id), null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name + if (p.id == "default") "  (default)" else "", style = MaterialTheme.typography.titleMedium)
                        Text(p.description + if (p.overridden) " · customised" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button({ vm.apply(p) }) { Text("Apply") }
                    TextButton({ editing = p to false }) { Text("Edit") }
                    TextButton({ vm.duplicate(p) }) { Text("Duplicate") }
                    if (!p.builtIn) TextButton({ vm.delete(p) }) { Text("Delete") }
                    if (p.builtIn && p.overridden) TextButton({ vm.reset(p) }) { Text("Reset") }
                }
            }
        }
    }
    editing?.let { (p, isNew) ->
        ProfileEditor(p, isNew, s, { editing = null }) { name, spec -> vm.save(if (isNew) null else p?.id, name, spec); editing = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditor(p: Preset?, isNew: Boolean, st: AcState, onDismiss: () -> Unit, onSave: (String, ProfileSpec) -> Unit) {
    val init = remember(p) { p?.let { ProfileSpec.fromCommands(it.commands) } ?: ProfileSpec(st.targetTemp, st.mode, st.fan, st.boost) }
    var name by remember { mutableStateOf(if (isNew) "" else p?.name.orEmpty()) }
    var temp by remember { mutableFloatStateOf(init.temp) }
    var mode by remember { mutableStateOf(init.mode) }
    var fan by remember { mutableStateOf(init.fan) }
    var boost by remember { mutableStateOf(init.boost) }
    var vs by remember { mutableStateOf(init.vSwing) }
    var hs by remember { mutableStateOf(init.hSwing) }
    var disp by remember { mutableStateOf(init.display) }
    val nameEditable = p == null || !p.builtIn

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (isNew) "New profile" else "Edit ${p?.name}", style = MaterialTheme.typography.titleLarge)
            if (nameEditable) OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Temperature ${temp.toInt()}°C")
            Slider(temp, { temp = it.roundToInt().toFloat() }, valueRange = AcLimits.MIN_TEMP..AcLimits.MAX_TEMP, steps = 13)
            Text("Mode"); ChipRow(availableModes(), mode, { it.label }, null, true) { mode = it }
            Text("Fan"); ChipRow(FanSpeed.values().toList(), fan, { it.label }, null, true) { fan = it }
            Text("Power level"); ChipRow(BoostMode.values().toList(), boost, { it.label }, null, true) { boost = it }
            Text("Louvres and display (optional – “Leave” keeps whatever the AC has)", style = MaterialTheme.typography.labelLarge)
            Text("Vertical"); ChipRow(listOf(-1, 0, 1, 2, 3, 4, 5), vs ?: -1, { if (it < 0) "Leave" else if (it == 0) "Swing" else "$it" }, null, true) { vs = if (it < 0) null else it }
            Text("Horizontal"); ChipRow(listOf(-1, 0, 1, 2, 3, 4, 5), hs ?: -1, { if (it < 0) "Leave" else if (it == 0) "Swing" else "$it" }, null, true) { hs = if (it < 0) null else it }
            Text("Display light"); ChipRow(listOf(-1, 1, 0), when (disp) { null -> -1; true -> 1; false -> 0 }, { when (it) { -1 -> "Leave"; 1 -> "On"; else -> "Off" } }, null, true) { disp = when (it) { -1 -> null; 1 -> true; else -> false } }
            Button({ onSave(name.ifBlank { p?.name.orEmpty() }, ProfileSpec(temp, mode, fan, boost, vs, hs, disp)) },
                enabled = !nameEditable || name.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Save") }
            Spacer(Modifier.height(24.dp))
        }
    }
}
