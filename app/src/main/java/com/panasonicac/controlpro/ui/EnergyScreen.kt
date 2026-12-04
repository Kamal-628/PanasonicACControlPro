package com.panasonicac.controlpro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnergyScreen(vm: EnergyViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val range by vm.range.collectAsStateWithLifecycle()
    ScreenColumn("Energy") {
        Banner("MirAIe gives this app no verified energy readings. What is real here: how long your AC was ON (from its reported status). kWh and cost appear only if YOU enter an average wattage, and are then clearly an estimate. Demo-mode runtime is never counted.",
            MaterialTheme.colorScheme.tertiary)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            EnergyRange.values().forEachIndexed { i, r ->
                SegmentedButton(range == r, { vm.setRange(r) }, SegmentedButtonDefaults.itemShape(i, EnergyRange.values().size)) { Text(r.label) }
            }
        }
        val u = ui
        if (u == null) CircularProgressIndicator() else {
            SectionCard {
                Text("%.1f h".format(u.hours), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Light)
                Text("measured AC-on time", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (u.settings.avgWatts > 0) Text("≈ %.2f kWh ESTIMATE · ≈ ${u.settings.currency}%.2f".format(u.totalKwh, u.cost), color = MaterialTheme.colorScheme.tertiary)
                else Text("Enter an average wattage below to see an optional kWh/cost estimate.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                val bar = MaterialTheme.colorScheme.primary; val grid = MaterialTheme.colorScheme.surfaceVariant
                Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                    val max = (u.bars.maxOrNull() ?: 0.0).coerceAtLeast(0.1)
                    val n = u.bars.size; val gap = 4.dp.toPx(); val w = (size.width - gap * (n - 1)) / n
                    drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 2f)
                    u.bars.forEachIndexed { i, v ->
                        val h = (v / max * size.height).toFloat().coerceAtLeast(if (v > 0) 3f else 0f)
                        drawRoundRect(bar, Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(4.dp.toPx()))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(u.labels.first(), style = MaterialTheme.typography.labelSmall)
                    Text(if (range == EnergyRange.DAY) "hour of day" else "day of month", style = MaterialTheme.typography.labelSmall)
                    Text(u.labels.last(), style = MaterialTheme.typography.labelSmall)
                }
            }
            SectionCard("Optional estimate settings") {
                var price by remember(u.settings.pricePerKwh) { mutableStateOf(u.settings.pricePerKwh.toString()) }
                var watts by remember(u.settings.avgWatts) { mutableStateOf(u.settings.avgWatts.toString()) }
                var cur by remember(u.settings.currency) { mutableStateOf(u.settings.currency) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(cur, { cur = it; vm.setCurrency(it) }, label = { Text("Currency") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(price, { price = it; it.toFloatOrNull()?.let(vm::setPrice) }, label = { Text("Price / kWh") }, singleLine = true, modifier = Modifier.weight(2f))
                }
                OutlinedTextField(watts, { watts = it; it.toIntOrNull()?.takeIf { w -> w in 0..6000 }?.let(vm::setWatts) },
                    label = { Text("Average power while ON (watts, optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Leave 0 to hide estimates. Inverter ACs vary a lot; use a plug-in meter reading if you want a meaningful number.") })
            }
        }
    }
}
