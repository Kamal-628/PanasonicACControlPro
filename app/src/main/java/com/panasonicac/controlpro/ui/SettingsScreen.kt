@file:OptIn(ExperimentalMaterial3Api::class)

package com.panasonicac.controlpro.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.panasonicac.controlpro.data.settings.ThemeMode
import com.panasonicac.controlpro.domain.ConnectionStatus

@Composable
fun SettingsScreen(vm: SettingsViewModel = hiltViewModel(), onLogs: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val conn by vm.connection.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val busy by vm.signingIn.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export { json -> ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.import(ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty())
    }
    var confirmWipe by remember { mutableStateOf(false) }
    var id by remember { mutableStateOf(vm.account().orEmpty()) }
    var pw by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        ScreenColumn("Settings") {
            SectionCard("MirAIe account (real control)") {
                Text("Status: ${conn.label}" + if (s.demoMode) "  ·  DEMO MODE ON" else "  ·  REAL MODE")
                Text("Use the e-mail or mobile number (with +91) of your Panasonic MirAIe app account. Your AC must already be added in the MirAIe app.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(id, { id = it }, label = { Text("E-mail or +91… mobile") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pw, { pw = it }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ vm.signIn(id, pw); pw = "" }, enabled = !busy && id.isNotBlank() && pw.isNotBlank()) { Text(if (busy) "Signing in…" else "Sign in & test") }
                    if (vm.account() != null) OutlinedButton({ vm.signOut() }) { Text("Sign out") }
                }
                if (!s.demoMode && devices.size > 1) {
                    Text("Device", style = MaterialTheme.typography.labelLarge)
                    ChipRow(devices, devices.firstOrNull { it.id == s.selectedDevice } ?: devices.first(), { it.name }, null, true) { vm.selectDevice(it.id) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Demo mode (fake AC)", Modifier.weight(1f))
                    Switch(s.demoMode, { vm.setDemo(it) })
                }
            }
            SectionCard("Appearance") {
                ChipRow(ThemeMode.values().toList(), s.theme, { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }, null, true) { vm.setTheme(it) }
            }
            SectionCard("Privacy") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Keep a command history on this phone", Modifier.weight(1f)); Switch(s.logCommands, { vm.setLog(it) })
                }
                Text("Your login is stored encrypted on this phone only and is never put in backups. Automatic Android cloud backup is turned off for this app. The app talks only to Panasonic's MirAIe servers.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton({ confirmWipe = true }) { Text("Delete all my app data") }
            }
            SectionCard("Backup") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ exporter.launch("panasonic-ac-backup.json") }) { Text("Export") }
                    OutlinedButton({ importer.launch(arrayOf("application/json", "text/*")) }) { Text("Restore") }
                }
                Text("Includes schedules, presets, rules, energy settings and history. Restoring replaces current schedules, presets and rules.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionCard("Diagnostics & logs") {
                OutlinedButton(onLogs) { Text("Open command history & diagnostics") }
            }
            SectionCard("What is real, what is not") {
                Text("COMMUNITY-DOCUMENTED (unofficial MirAIe API, may change): login, status, power, temperature, mode, fan, Eco/Powerful, vertical and horizontal louvre, display light, clean, nanoe, one-shot AC timers. " +
                    "Optional features are enabled only if your AC reports them.\n" +
                    "LOCAL (this phone): recurring schedules, sleep timer, rules, profiles, energy estimates.\n" +
                    "SIMULATED: everything in Demo mode.\n" +
                    "UNAVAILABLE: Heat (cooling-only model), beep sound and Auto Clean (no verified command), Matter, metered energy, MirAIe's own cloud schedules/Default profile.\n" +
                    "A command shows ✓ only when the AC's status afterwards confirms it.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(12.dp))
    }
    if (confirmWipe) AlertDialog({ confirmWipe = false }, title = { Text("Delete all app data?") },
        text = { Text("Schedules, presets, rules, history and runtime data will be erased. Your MirAIe login is kept unless you sign out.") },
        confirmButton = { TextButton({ vm.clearAll(); confirmWipe = false }) { Text("Delete") } },
        dismissButton = { TextButton({ confirmWipe = false }) { Text("Cancel") } })
}

@Composable
fun LogsScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val cmd by vm.commandLog.collectAsStateWithLifecycle()
    val auto by vm.automationLog.collectAsStateWithLifecycle()
    val diag by vm.diagLines.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Logs", style = MaterialTheme.typography.titleLarge)
        }
        TabRow(tab) {
            listOf("Commands", "Automation", "Capabilities", "Diagnostics").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                0, 1 -> {
                    val l = if (tab == 0) cmd else auto
                    if (l.isEmpty()) Text("Nothing logged.")
                    l.forEach { Text(DateFormat.format("d MMM HH:mm:ss", it.ts).toString() + "  [" + it.source + "] " + it.message +
                        if (!it.ok) "  ✗" else "", style = MaterialTheme.typography.bodySmall) }
                }
                2 -> {
                    val st by vm.state.collectAsStateWithLifecycle()
                    val conn by vm.connection.collectAsStateWithLifecycle()
                    val err by vm.error.collectAsStateWithLifecycle()
                    Text("Connection: ${conn.label}" + (err?.let { "\nLast error: $it" } ?: ""))
                    Text("Model on file: CS-NU18BKY5WX (cooling-only). Model is not read from the cloud; capability below is what the AC actually reported.")
                    if (st.reported.isEmpty()) Text("Nothing reported yet. Sign in (not demo) and wait for “Connected”.")
                    else {
                        Text("Reported fields: " + st.reported.sorted().joinToString(", "))
                        listOf("acvs" to "Vertical louvre", "achs" to "Horizontal louvre", "acdc" to "Display light", "acec" to "Clean",
                            "acng" to "nanoe", "cnv" to "Converti8", "bzr" to "Beep sound (read-only)", "acem" to "Eco", "acpm" to "Powerful", "rmtmp" to "Room temperature")
                            .forEach { (f, n) -> Text((if (st.supports(f)) "✓ " else "✗ ") + n + "  ($f)") }
                    }
                    Text("Auto Clean schedule: no verified command. Beep control: no verified command format.", style = MaterialTheme.typography.bodySmall)
                }
                else -> {
                    Text("Redacted protocol log (memory only, newest first). Tokens and passwords are masked. Share this when reporting problems.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ vm.refresh() }) { Text("Test connection") }
                        OutlinedButton({ vm.clearDiag() }) { Text("Clear") }
                    }
                    SelectionContainer { Text(diag.joinToString("\n\n").ifBlank { "No events yet. Sign in or tap Test connection." }, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
