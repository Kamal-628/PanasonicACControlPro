package com.panasonicac.controlpro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.panasonicac.controlpro.work.ScheduleManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Time-zone or clock changed: re-plan every schedule so it still fires at the right wall-clock time. */
class TimeChangeReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun schedules(): ScheduleManager }

    override fun onReceive(context: Context, intent: Intent) {
        val schedules = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).schedules()
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch { try { schedules.rescheduleAll() } finally { pending.finish() } }
    }
}
