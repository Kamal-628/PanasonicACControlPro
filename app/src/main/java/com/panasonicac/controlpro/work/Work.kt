package com.panasonicac.controlpro.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.panasonicac.controlpro.data.AcRepository
import com.panasonicac.controlpro.data.db.RuleDao
import com.panasonicac.controlpro.data.db.ScheduleDao
import com.panasonicac.controlpro.data.db.ScheduleEntity
import com.panasonicac.controlpro.data.settings.Keys
import com.panasonicac.controlpro.data.settings.SettingsStore
import com.panasonicac.controlpro.domain.*
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

private val netConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

/** Runs a list of commands (or "toggle") in the background. Used by sleep timer, widget, tile. */
@HiltWorker
class CommandWorker @AssistedInject constructor(
    @Assisted ctx: Context, @Assisted params: WorkerParameters, private val repo: AcRepository
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val raw = inputData.getString(KEY_CMDS) ?: return Result.failure()
        val ok = repo.runEncoded(raw, inputData.getString(KEY_SOURCE) ?: "Background")
        return if (ok) Result.success() else if (runAttemptCount < 2) Result.retry() else Result.failure()
    }
    companion object {
        const val KEY_CMDS = "cmds"; const val KEY_SOURCE = "source"
        fun enqueue(ctx: Context, encoded: String, source: String, delayMs: Long = 0, tag: String? = null) {
            val b = OneTimeWorkRequestBuilder<CommandWorker>()
                .setInputData(workDataOf(KEY_CMDS to encoded, KEY_SOURCE to source))
                .setConstraints(netConstraint)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            if (delayMs > 0) b.setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            if (tag != null) b.addTag(tag)
            WorkManager.getInstance(ctx).enqueue(b.build())
        }
    }
}

/** Fires one schedule, then enqueues its next occurrence. */
@HiltWorker
class ScheduleWorker @AssistedInject constructor(
    @Assisted ctx: Context, @Assisted params: WorkerParameters,
    private val dao: ScheduleDao, private val repo: AcRepository, private val mgr: ScheduleManager,
    private val notifier: com.panasonicac.controlpro.data.Notifier
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val s = dao.get(inputData.getLong("id", -1)) ?: return Result.success()
        if (!s.enabled) return Result.success()
        if (runAttemptCount == 0) {
            if (s.oneTime) dao.upsert(s.copy(enabled = false))   // one-time: switch itself off, do not re-plan
            else {
                val at = Instant.ofEpochMilli(inputData.getLong("at", System.currentTimeMillis())).atZone(ZoneId.systemDefault())
                mgr.schedule(s, at.plusMinutes(1))
            }
        }
        val ok = repo.runEncoded(s.commands, "Schedule: ${s.name}")
        if (ok) { notifier.notify("Schedule ran", s.name.ifBlank { "Schedule" } + ": " + AcCommand.decodeAll(s.commands).joinToString { it.describe() }); return Result.success() }
        if (runAttemptCount < 2) return Result.retry()
        notifier.notify("Schedule failed", (s.name.ifBlank { "Schedule" }) + " could not be applied. Check Settings → Logs.")
        return Result.failure()
    }
}

/** Battery-friendly 15-minute REST poll, only enabled while automation rules exist. */
@HiltWorker
class PollWorker @AssistedInject constructor(
    @Assisted ctx: Context, @Assisted params: WorkerParameters, private val repo: AcRepository
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!repo.isDemo.value) repo.refresh()   // state collector in the repository evaluates the rules
        return Result.success()
    }
}

@Singleton
class ScheduleManager @Inject constructor(@ApplicationContext private val ctx: Context, private val dao: ScheduleDao) {
    private fun tag(id: Long) = "schedule-$id"
    /** WorkManager timing is approximate (can slip a few minutes in Doze). */
    fun schedule(s: ScheduleEntity, after: ZonedDateTime = ZonedDateTime.now()) {
        val next = ScheduleTime.next(after, s.hour, s.minute, s.daysMask) ?: return
        val delay = ScheduleTime.delayMs(ZonedDateTime.now(), next)
        WorkManager.getInstance(ctx).enqueue(
            OneTimeWorkRequestBuilder<ScheduleWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setConstraints(netConstraint).addTag(tag(s.id))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .setInputData(workDataOf("id" to s.id, "at" to next.toInstant().toEpochMilli())).build()
        )
    }
    fun cancel(id: Long) { WorkManager.getInstance(ctx).cancelAllWorkByTag(tag(id)) }
    fun reschedule(s: ScheduleEntity) { cancel(s.id); if (s.enabled) schedule(s) }
    suspend fun rescheduleAll() { dao.getAll().forEach { reschedule(it) } }
}

@Singleton
class SleepManager @Inject constructor(@ApplicationContext private val ctx: Context, private val settings: SettingsStore) {
    suspend fun start(c: SleepConfig) {
        cancel()
        SleepPlanner.plan(c).forEach { st ->
            CommandWorker.enqueue(ctx, AcCommand.encodeAll(st.commands), "Sleep timer", st.offsetMin * 60_000L, TAG)
        }
        settings.set(Keys.SLEEP_ENDS, System.currentTimeMillis() + c.durationMin * 60_000L)
    }
    suspend fun cancel() {
        WorkManager.getInstance(ctx).cancelAllWorkByTag(TAG)
        settings.set(Keys.SLEEP_ENDS, 0L)
    }
    companion object { const val TAG = "sleep" }
}

@Singleton
class PollManager @Inject constructor(@ApplicationContext private val ctx: Context, private val rules: RuleDao) {
    suspend fun sync() {
        val wm = WorkManager.getInstance(ctx)
        if (rules.enabled().isEmpty()) wm.cancelUniqueWork("automation-poll")
        else wm.enqueueUniquePeriodicWork("automation-poll", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PollWorker>(15, TimeUnit.MINUTES).setConstraints(netConstraint).build())
    }
}
