package com.panasonicac.controlpro.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.domain.*

private val louvre = listOf(0, 1, 2, 3, 4, 5)
private fun louvreLabel(p: Int) = if (p == 0) "Swing" else "$p"

/**
 * Every control here is gated on the AC having reported the matching status field.
 * If it did not, we show why it is unavailable instead of a button that does nothing.
 */
@Composable
fun AdvancedScreen(onBack: () -> Unit, vm: AdvancedViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val cmd by vm.cmd.collectAsStateWithLifecycle()
    val demo by vm.demo.collectAsStateWithLifecycle()
    val busy = cmd is CommandUi.Pending
    ScreenColumn("Airflow & features", actions = { IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } }) {
        CommandStatus(cmd)
        if (s.reported.isEmpty() && !demo) Banner("The AC has not reported its features yet. Go back, wait for “Connected”, then reopen this screen.", MaterialTheme.colorScheme.tertiary)

        SectionCard("Vertical airflow (up–down louvre)") {
            if (s.supports(Field.ACVS)) {
                ChipRow(louvre, s.vSwing ?: -1, ::louvreLabel, null, !busy) { vm.act(AcCommand.VSwing(it)) }
                Text("“Swing” = swing ON (louvre moves). Picking 1–5 = swing OFF with a fixed position (which number is highest is unverified).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Unavailable("Vertical swing", "your AC has not reported the vertical louvre (acvs).")
        }
        SectionCard("Horizontal airflow (left–right louvre)") {
            if (s.supports(Field.ACHS)) ChipRow(louvre, s.hSwing ?: -1, ::louvreLabel, null, !busy) { vm.act(AcCommand.HSwing(it)) }
            else Unavailable("Horizontal swing", "your AC has not reported a horizontal louvre (achs). Many cooling-only models have a fixed one.")
        }
        SectionCard("Features") {
            Toggle("Indoor display light", s.display, s.supports(Field.ACDC), !busy, "not reported by your AC (acdc).") { vm.act(AcCommand.Display(it)) }
            HorizontalDivider()
            if (!s.supports(Field.ACEC)) Unavailable("Clean (self-clean)", "not reported by your AC (acec).")
            else Toggle("Clean (self-clean)", s.clean, true, !busy && (!s.power || s.clean == true),
                "", note = if (s.power && s.clean != true) "Only works while the AC is switched off." else null) { vm.act(AcCommand.Clean(it)) }
            HorizontalDivider()
            if (s.supports(Field.CNV)) {
                Text("Converti8 capacity: ${s.converti?.let { "$it%" } ?: "unknown"}", style = MaterialTheme.typography.titleSmall)
                ChipRow(listOf(0, 40, 50, 60, 70, 80, 90, 100, 110), s.converti ?: -1, { if (it == 0) "Off" else "$it%" }, null, !busy) { vm.act(AcCommand.Converti(it)) }
                Text("Experimental: your AC reports Converti (cnv) but the value type is documented by one source only. Success shows only if the AC status echoes the new value; cooling mode only.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Unavailable("Converti8", "not reported by your AC (cnv).")
            HorizontalDivider()
            Toggle("nanoe air purifier", s.nanoe, s.supports(Field.ACNG), !busy, "not reported by your AC (acng) – this model probably has no nanoe.") { vm.act(AcCommand.Nanoe(it)) }
            HorizontalDivider()
            if (s.supports(Field.BZR)) {
                Text("Beep sound: " + if (s.buzzer == true) "on" else "off", style = MaterialTheme.typography.titleSmall)
                Text("Read-only. Your AC reports it (bzr), but the command to change it has not been verified anywhere, and this firmware silently ignores wrongly formatted values – so no switch is offered.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else Unavailable("Beep sound", "your AC does not report it (bzr), and no verified command exists.")
            Unavailable("Auto Clean schedule", "no verified command found. “Clean” above is the only verified clean function.")
        }
    }
}

@Composable
private fun Toggle(title: String, value: Boolean?, supported: Boolean, enabled: Boolean, why: String, note: String? = null, onChange: (Boolean) -> Unit) {
    if (!supported) { Unavailable(title, why); return }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value == true, onChange, enabled = enabled)
    }
}
