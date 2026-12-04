package com.panasonicac.controlpro.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import com.panasonicac.controlpro.data.db.*
import com.panasonicac.controlpro.data.miraie.CredentialStore
import com.panasonicac.controlpro.data.miraie.DemoController
import com.panasonicac.controlpro.data.miraie.MirAIeController
import com.panasonicac.controlpro.data.settings.Keys
import com.panasonicac.controlpro.data.settings.SettingsStore
import com.panasonicac.controlpro.domain.*
import com.panasonicac.controlpro.widget.AcWidget
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Single entry point for UI, schedules, widgets and automation. Chooses real vs demo controller. */
@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class AcRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val real: MirAIeController,
    private val demo: DemoController,
    private val settings: SettingsStore,
    private val creds: CredentialStore,
    private val db: AppDatabase,
    private val notifier: Notifier
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val isDemo: StateFlow<Boolean> = settings.settings.map { it.demoMode }.stateIn(scope, SharingStarted.Eagerly, true)
    private val active: Flow<AcController> = isDemo.map { if (it) demo else real }
    private fun current(): AcController = if (isDemo.value) demo else real

    val state: StateFlow<AcState> = active.flatMapLatest { it.state }.stateIn(scope, SharingStarted.Eagerly, AcState())
    val connection: StateFlow<ConnectionStatus> = active.flatMapLatest { it.connection }.stateIn(scope, SharingStarted.Eagerly, ConnectionStatus.DEMO)
    val devices: StateFlow<List<AcDevice>> = active.flatMapLatest { it.devices }.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val lastError: StateFlow<String?> = active.flatMapLatest { it.lastError }.stateIn(scope, SharingStarted.Eagerly, null)

    private fun rows() = db.presets().observeAll()
    /** User-created profiles only. */
    val customPresets: Flow<List<Preset>> = rows().map { l ->
        l.filter { !it.name.startsWith(OVERRIDE) }
            .map { Preset("c${it.id}", it.name, describe(AcCommand.decodeAll(it.commands)), AcCommand.decodeAll(it.commands), builtIn = false) }
    }
    /** Built-in presets (with the user's customisations applied) followed by custom profiles. */
    val allPresets: Flow<List<Preset>> = rows().map { l ->
        val over = l.filter { it.name.startsWith(OVERRIDE) }.associateBy { it.name.removePrefix(OVERRIDE) }
        BuiltInPresets.all.map { b ->
            val o = over[b.id]
            if (o == null) b else { val c = AcCommand.decodeAll(o.commands); b.copy(commands = c, description = describe(c), overridden = true) }
        } + l.filter { !it.name.startsWith(OVERRIDE) }.map {
            val c = AcCommand.decodeAll(it.commands); Preset("c${it.id}", it.name, describe(c), c, builtIn = false)
        }
    }
    private fun describe(c: List<AcCommand>): String {
        val sp = ProfileSpec.fromCommands(c)
        return "${sp.temp.toInt()}°C · ${sp.mode.label} · Fan ${sp.fan.label}" + if (sp.boost != BoostMode.NONE) " · ${sp.boost.label}" else ""
    }

    private var onSince: Long? = null
    private var lastCachedKey: Triple<Boolean, Float, Float?>? = null
    private val lastFired = mutableMapOf<Long, Long>()
    private val evalMutex = Mutex()

    init {
        scope.launch { state.collect { s -> onState(s) } }
        scope.launch { db.events().prune(System.currentTimeMillis() - 90L * 86_400_000) }
    }

    private suspend fun onState(s: AcState) {
        if (s.updatedAt == 0L) return
        val now = System.currentTimeMillis()
        // 1. runtime tracking (real device only – demo must not pollute energy stats)
        if (!isDemo.value) {
            val open = db.runtime().open()
            when {
                s.power && open == null -> db.runtime().insert(RuntimeEntity(startMs = now, endMs = null, lastSeenMs = now))
                s.power && open != null -> db.runtime().update(open.copy(lastSeenMs = now))
                !s.power && open != null -> {
                    val end = if (now - open.lastSeenMs < 2 * 3_600_000L) now else open.lastSeenMs
                    db.runtime().update(open.copy(endMs = end, lastSeenMs = end))
                }
            }
        }
        if (s.power && onSince == null) onSince = now
        if (!s.power) onSince = null
        // 2. cache for widget / tile
        val key = Triple(s.power, s.targetTemp, s.roomTemp)
        if (key != lastCachedKey) {
            lastCachedKey = key
            settings.cache(s)
            runCatching { AcWidget().updateAll(ctx) }
        }
        // 3. automation
        scope.launch { evalMutex.withLock { evaluate(s) } }
    }

    private suspend fun evaluate(s: AcState) {
        val rules = db.rules().enabled()
        if (rules.isEmpty()) return
        val now = System.currentTimeMillis()
        val since = db.runtime().open()?.startMs ?: onSince
        val actions = AutomationEngine.evaluate(
            s, rules.mapNotNull { r -> runCatching { Rule(r.id, RuleType.valueOf(r.type), r.paramA, r.paramB) }.getOrNull() },
            now, if (s.power) since else null, lastFired
        )
        for (a in actions) {
            lastFired[a.ruleId] = now
            db.events().insert(EventEntity(ts = now, category = "AUTOMATION", source = "Rule", message = a.summary, ok = true))
            if (a.commands.isNotEmpty()) execute(a.commands, "Automation")
            a.notification?.let { notifier.notify("Panasonic AC", it) }
        }
    }

    private val cmdMutex = Mutex()

    /**
     * Commands are serialised (one batch at a time) so rapid taps cannot interleave. Optional features the AC never
     * reported (swing, display, clean, nanoe) are skipped – and we say so – instead of being sent blindly.
     */
    suspend fun execute(cmds: List<AcCommand>, source: String): CommandResult = cmdMutex.withLock {
        if (cmds.isEmpty()) return@withLock CommandResult.Failed("Nothing to send")
        val st = state.value
        val demoNow = isDemo.value
        val allowed = cmds.filter { c -> demoNow || c.requiredField()?.let { st.supports(it) } ?: true }
        val skipped = cmds - allowed.toSet()
        if (allowed.isEmpty()) return@withLock CommandResult.Failed("Not supported by this AC: " + skipped.joinToString { it.describe() })
        var r = current().send(allowed)
        if (skipped.isNotEmpty() && r.ok) r = CommandResult.Unconfirmed(r.message + " · skipped (AC did not report support): " + skipped.joinToString { it.describe() })
        if (settings.current().logCommands) {
            db.events().insert(EventEntity(
                ts = System.currentTimeMillis(), category = "COMMAND", source = source,
                message = allowed.joinToString(", ") { it.describe() } + " → " + r.message, ok = r.ok
            ))
        }
        r
    }

    /** One-shot ON/OFF timers held by the AC/cloud (not by this phone). [offAt]/[onAt] = epoch ms, 0 = none. */
    suspend fun setCloudTimers(offAt: Long, onAt: Long): CommandResult {
        val now = System.currentTimeMillis()
        fun secs(at: Long) = if (at > now) ((at - now) / 1000).toInt() else -1
        val r = execute(listOf(AcCommand.CloudTimer(secs(offAt), secs(onAt))), "AC timer")
        if (r.ok) { settings.set(Keys.TIMER_OFF, if (secs(offAt) > 0) offAt else 0L); settings.set(Keys.TIMER_ON, if (secs(onAt) > 0) onAt else 0L) }
        return r
    }

    suspend fun togglePower(source: String) = execute(listOf(AcCommand.Power(!state.value.power)), source)
    suspend fun applyPreset(p: Preset, source: String = "Preset ${p.name}") = execute(p.commands, source)

    /** Used by WorkManager (schedules, sleep timer, widget). */
    suspend fun runEncoded(raw: String, source: String): Boolean {
        if (raw == "toggle") { if (!isDemo.value) real.refresh(); return togglePower(source).ok }
        return execute(AcCommand.decodeAll(raw), source).ok
    }

    suspend fun refresh() { current().refresh() }
    fun setForeground(fg: Boolean) { demo.setForeground(fg && isDemo.value); real.setForeground(fg && !isDemo.value) }

    suspend fun selectDevice(id: String) = current().selectDevice(id)

    suspend fun signIn(id: String, pw: String): Result<Unit> {
        creds.save(id, pw)
        real.reset()
        val r = real.connect()
        if (r.isSuccess) settings.set(Keys.DEMO, false) else creds.clear()
        return r
    }

    suspend fun signOut() {
        creds.clear(); real.reset(); settings.set(Keys.DEMO, true)
    }

    fun savedAccount(): String? = creds.savedIdentifier()

    suspend fun saveCustomPreset(name: String, s: AcState) {
        val cmds = listOf(AcCommand.Power(true), AcCommand.Mode(s.mode), AcCommand.Boost(s.boost),
            AcCommand.Temperature(s.targetTemp), AcCommand.Fan(s.fan))
        db.presets().insert(PresetEntity(name = name.trim().ifBlank { "Custom" }, commands = AcCommand.encodeAll(cmds)))
    }
    suspend fun deleteCustomPreset(p: Preset) {
        p.id.removePrefix("c").toLongOrNull()?.let { id -> db.presets().getAll().firstOrNull { it.id == id }?.let { db.presets().delete(it) } }
    }

    /** Save a profile. id == null creates a new custom profile; "cN" edits it; a built-in id stores a customisation of it. */
    suspend fun saveProfile(id: String?, name: String, cmds: List<AcCommand>) {
        val enc = AcCommand.encodeAll(cmds)
        when {
            id == null -> db.presets().insert(PresetEntity(name = name.trim().ifBlank { "Profile" }, commands = enc))
            id.startsWith("c") -> id.drop(1).toLongOrNull()?.let { db.presets().upsert(PresetEntity(it, name.trim().ifBlank { "Profile" }, enc)) }
            else -> {
                val row = db.presets().getAll().firstOrNull { it.name == OVERRIDE + id }
                db.presets().upsert(PresetEntity(row?.id ?: 0, OVERRIDE + id, enc))
            }
        }
    }
    suspend fun duplicateProfile(p: Preset) { saveProfile(null, p.name + " copy", p.commands) }
    suspend fun resetBuiltIn(id: String) {
        db.presets().getAll().firstOrNull { it.name == OVERRIDE + id }?.let { db.presets().delete(it) }
    }

    companion object { const val OVERRIDE = "builtin:" }
}
