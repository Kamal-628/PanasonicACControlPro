package com.panasonicac.controlpro.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.panasonicac.controlpro.data.AcRepository
import com.panasonicac.controlpro.data.BackupManager
import com.panasonicac.controlpro.data.db.*
import com.panasonicac.controlpro.data.miraie.DiagLog
import com.panasonicac.controlpro.data.settings.AppSettings
import com.panasonicac.controlpro.data.settings.Keys
import com.panasonicac.controlpro.data.settings.SettingsStore
import com.panasonicac.controlpro.data.settings.ThemeMode
import com.panasonicac.controlpro.domain.*
import com.panasonicac.controlpro.work.PollManager
import com.panasonicac.controlpro.work.ScheduleManager
import com.panasonicac.controlpro.work.SleepManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

private fun <T> Flow<T>.eager(vm: ViewModel, init: T) = stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5000), init)

@HiltViewModel
class AppViewModel @Inject constructor(store: SettingsStore) : ViewModel() {
    val settings: StateFlow<AppSettings> = store.settings.eager(this, AppSettings())
}

// ---------------- Dashboard ----------------
/** What the user sees for the latest command: not yet sent, waiting for the AC, or the honest result. */
sealed interface CommandUi {
    data object Idle : CommandUi
    data class Pending(val what: String) : CommandUi
    data class Done(val result: CommandResult) : CommandUi
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(private val repo: AcRepository) : ViewModel() {
    val state = repo.state
    val connection = repo.connection
    val demo = repo.isDemo
    val error = repo.lastError
    val presets = repo.allPresets.eager(this, BuiltInPresets.all)
    private val _cmd = MutableStateFlow<CommandUi>(CommandUi.Idle); val cmd: StateFlow<CommandUi> = _cmd
    val busy: StateFlow<Boolean> = _cmd.map { it is CommandUi.Pending }.eager(this, false)
    private val _pending = MutableStateFlow<Float?>(null); val pendingTemp: StateFlow<Float?> = _pending

    init {
        viewModelScope.launch {
            _pending.filterNotNull().debounce(700).collectLatest { t ->
                run(listOf(AcCommand.Temperature(t)), "temperature")
                if (_pending.value == t) _pending.value = null
            }
        }
    }

    private suspend fun run(cmds: List<AcCommand>, what: String) {
        _cmd.value = CommandUi.Pending(what)
        _cmd.value = CommandUi.Done(repo.execute(cmds, "App"))
    }
    fun act(cmd: AcCommand) { if (_cmd.value is CommandUi.Pending) return; viewModelScope.launch { run(listOf(cmd), cmd.describe()) } }
    fun setTemp(t: Float) { _pending.value = t.coerceIn(AcLimits.MIN_TEMP, AcLimits.MAX_TEMP) }
    fun nudge(delta: Float) { setTemp((_pending.value ?: state.value.targetTemp) + delta) }
    fun preset(p: Preset) { if (_cmd.value is CommandUi.Pending) return; viewModelScope.launch { _cmd.value = CommandUi.Pending(p.name); _cmd.value = CommandUi.Done(repo.applyPreset(p)) } }
    fun refresh() { viewModelScope.launch { repo.refresh() } }
}

// ---------------- Advanced controls (swing, display, clean, nanoe) ----------------
@HiltViewModel
class AdvancedViewModel @Inject constructor(private val repo: AcRepository) : ViewModel() {
    val state = repo.state
    val demo = repo.isDemo
    private val _cmd = MutableStateFlow<CommandUi>(CommandUi.Idle); val cmd: StateFlow<CommandUi> = _cmd
    fun act(c: AcCommand) { if (_cmd.value is CommandUi.Pending) return; viewModelScope.launch { _cmd.value = CommandUi.Pending(c.describe()); _cmd.value = CommandUi.Done(repo.execute(listOf(c), "App")) } }
}

// ---------------- Profiles ----------------
@HiltViewModel
class ProfilesViewModel @Inject constructor(private val repo: AcRepository) : ViewModel() {
    val presets = repo.allPresets.eager(this, BuiltInPresets.all)
    val state = repo.state
    val demo = repo.isDemo
    private val _cmd = MutableStateFlow<CommandUi>(CommandUi.Idle); val cmd: StateFlow<CommandUi> = _cmd
    fun apply(p: Preset) { if (_cmd.value is CommandUi.Pending) return; viewModelScope.launch { _cmd.value = CommandUi.Pending(p.name); _cmd.value = CommandUi.Done(repo.applyPreset(p)) } }
    fun save(id: String?, name: String, spec: ProfileSpec) { viewModelScope.launch { repo.saveProfile(id, name, spec.toCommands()) } }
    fun delete(p: Preset) { viewModelScope.launch { repo.deleteCustomPreset(p) } }
    fun reset(p: Preset) { viewModelScope.launch { repo.resetBuiltIn(p.id) } }
    fun duplicate(p: Preset) { viewModelScope.launch { repo.duplicateProfile(p) } }
}

// ---------------- Schedules ----------------
@HiltViewModel
class SchedulesViewModel @Inject constructor(
    private val dao: ScheduleDao, private val mgr: ScheduleManager, private val repo: AcRepository, store: SettingsStore
) : ViewModel() {
    val schedules = dao.observeAll().eager(this, emptyList())
    val settings = store.settings.eager(this, AppSettings())
    val demo = repo.isDemo
    private val _cmd = MutableStateFlow<CommandUi>(CommandUi.Idle); val cmd: StateFlow<CommandUi> = _cmd
    /** minutes from now; null = leave that timer as it is, 0 = cancel it */
    fun setTimers(offMin: Int?, onMin: Int?) = viewModelScope.launch {
        val st = settings.value; val now = System.currentTimeMillis()
        fun at(m: Int?, old: Long) = when { m == null -> old; m <= 0 -> 0L; else -> now + m * 60_000L }
        _cmd.value = CommandUi.Pending("AC timer")
        _cmd.value = CommandUi.Done(repo.setCloudTimers(at(offMin, st.timerOffAt), at(onMin, st.timerOnAt)))
    }
    fun save(e: ScheduleEntity) = viewModelScope.launch {
        val id = dao.upsert(e); mgr.reschedule(e.copy(id = if (e.id == 0L) id else e.id))
    }
    fun delete(e: ScheduleEntity) = viewModelScope.launch { mgr.cancel(e.id); dao.delete(e) }
}

// ---------------- Energy ----------------
enum class EnergyRange(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month") }
data class EnergyUi(val labels: List<String>, val kwh: List<Double>, val bars: List<Double>, val totalKwh: Double, val cost: Double, val hours: Double, val settings: AppSettings)

@HiltViewModel
class EnergyViewModel @Inject constructor(runtime: RuntimeDao, private val store: SettingsStore) : ViewModel() {
    private val _range = MutableStateFlow(EnergyRange.WEEK); val range: StateFlow<EnergyRange> = _range
    fun setRange(r: EnergyRange) { _range.value = r }
    fun setPrice(v: Float) = viewModelScope.launch { store.set(Keys.PRICE, v) }
    fun setWatts(v: Int) = viewModelScope.launch { store.set(Keys.WATTS, v) }
    fun setCurrency(v: String) = viewModelScope.launch { store.set(Keys.CURRENCY, v.take(4)) }

    val ui: StateFlow<EnergyUi?> = combine(_range, runtime.observeSince(System.currentTimeMillis() - 32L * 86_400_000), store.settings) { r, rows, st ->
        val zone = ZoneId.systemDefault(); val now = System.currentTimeMillis()
        val today = LocalDate.now(zone)
        val buckets: List<Pair<Long, Long>>; val labels: List<String>
        if (r == EnergyRange.DAY) {
            val start = today.atStartOfDay(zone)
            buckets = (0 until 24).map { start.plusHours(it.toLong()).toInstant().toEpochMilli() to start.plusHours(it + 1L).toInstant().toEpochMilli() }
            labels = (0 until 24).map { "$it" }
        } else {
            val n = if (r == EnergyRange.WEEK) 7 else 30
            val days = (n - 1 downTo 0).map { today.minusDays(it.toLong()) }
            buckets = days.map { it.atStartOfDay(zone).toInstant().toEpochMilli() to it.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
            labels = days.map { it.dayOfMonth.toString() }
        }
        val hours = EnergyEstimator.hoursPerBucket(rows.map { Span(it.startMs, it.endMs) }, buckets, now)
        val kwh = hours.map { EnergyEstimator.kwh(it, st.avgWatts) }
        EnergyUi(labels, kwh, hours, kwh.sum(), kwh.sum() * st.pricePerKwh, hours.sum(), st)
    }.eager(this, null)
}

// ---------------- Automation ----------------
@HiltViewModel
class AutomationViewModel @Inject constructor(
    private val rules: RuleDao, events: EventDao, private val repo: AcRepository,
    private val sleep: SleepManager, private val poll: PollManager, private val sched: ScheduleDao,
    private val schedMgr: ScheduleManager, store: SettingsStore
) : ViewModel() {
    val ruleList = rules.observeAll().eager(this, emptyList())
    val history = events.observe("AUTOMATION", 30).eager(this, emptyList())
    val sleepEndsAt = store.settings.map { it.sleepEndsAt }.eager(this, 0L)
    val state = repo.state

    fun saveRule(e: RuleEntity) = viewModelScope.launch { rules.upsert(e); poll.sync() }
    fun deleteRule(e: RuleEntity) = viewModelScope.launch { rules.delete(e); poll.sync() }
    fun startSleep(c: SleepConfig) = viewModelScope.launch { sleep.start(c) }
    fun cancelSleep() = viewModelScope.launch { sleep.cancel() }
    fun away() = viewModelScope.launch { repo.applyPreset(BuiltInPresets.all.first { it.id == "away" }, "Away mode") }
    fun createWakeUp(hour: Int, minute: Int, temp: Float) = viewModelScope.launch {
        val cmds = listOf(AcCommand.Power(true), AcCommand.Mode(AcMode.COOL), AcCommand.Temperature(temp), AcCommand.Fan(FanSpeed.AUTO))
        val e = ScheduleEntity(name = "Wake-up", hour = hour, minute = minute, daysMask = Days.ALL, commands = AcCommand.encodeAll(cmds))
        val id = sched.upsert(e); schedMgr.reschedule(e.copy(id = id))
    }
}

// ---------------- Settings / Logs ----------------
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: AcRepository, private val store: SettingsStore,
    private val backup: BackupManager, val diag: DiagLog, events: EventDao
) : ViewModel() {
    val settings = store.settings.eager(this, AppSettings())
    val connection = repo.connection
    val devices = repo.devices
    val error = repo.lastError
    val commandLog = events.observe("COMMAND", 100).eager(this, emptyList())
    val automationLog = events.observe("AUTOMATION", 100).eager(this, emptyList())
    val diagLines = diag.lines
    val state = repo.state
    private val _msg = MutableSharedFlow<String>(extraBufferCapacity = 4); val messages = _msg.asSharedFlow()
    private val _signingIn = MutableStateFlow(false); val signingIn: StateFlow<Boolean> = _signingIn

    fun account() = repo.savedAccount()
    fun signIn(id: String, pw: String) = viewModelScope.launch {
        _signingIn.value = true
        val r = repo.signIn(id.trim(), pw)
        _signingIn.value = false
        _msg.emit(if (r.isSuccess) "Signed in. Real control is now active." else "Sign-in failed: ${r.exceptionOrNull()?.message}")
    }
    fun signOut() = viewModelScope.launch { repo.signOut(); _msg.emit("Signed out. Back to demo mode.") }
    fun setDemo(on: Boolean) = viewModelScope.launch { store.set(Keys.DEMO, on) }
    fun setTheme(t: ThemeMode) = viewModelScope.launch { store.set(Keys.THEME, t.name) }
    fun setLog(on: Boolean) = viewModelScope.launch { store.set(Keys.LOG, on) }
    fun selectDevice(id: String) = viewModelScope.launch { repo.selectDevice(id); repo.refresh() }
    fun clearAll() = viewModelScope.launch { backup.clearAll(); _msg.emit("All schedules, presets, rules, history and runtime data deleted.") }
    fun clearDiag() = diag.clear()
    fun export(write: suspend (String) -> Unit) = viewModelScope.launch { runCatching { write(backup.export()) }
        .onSuccess { _msg.emit("Backup saved") }.onFailure { _msg.emit("Export failed: ${it.message}") } }
    fun import(text: String) = viewModelScope.launch { runCatching { backup.import(text) }
        .onSuccess { _msg.emit("Backup restored") }.onFailure { _msg.emit("Import failed: ${it.message}") } }
    fun refresh() = viewModelScope.launch { repo.refresh() }
}
