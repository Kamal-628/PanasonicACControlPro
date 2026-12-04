package com.panasonicac.controlpro.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.panasonicac.controlpro.domain.AcState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Top-level so the home-screen widget and Quick Settings tile can read it without Hilt. */
val Context.acPrefs: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val demoMode: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val pricePerKwh: Float = 0f,
    val currency: String = "₹",
    val avgWatts: Int = 0,
    val logCommands: Boolean = true,
    val selectedDevice: String = "",
    val sleepEndsAt: Long = 0L,
    /** When the one-shot AC timers we last sent will fire (epoch ms, 0 = none). Local record only. */
    val timerOffAt: Long = 0L,
    val timerOnAt: Long = 0L
)

data class CachedState(val power: Boolean, val target: Float, val room: Float?, val updatedAt: Long, val demo: Boolean)

object Keys {
    val DEMO = booleanPreferencesKey("demo_mode")
    val THEME = stringPreferencesKey("theme")
    val PRICE = floatPreferencesKey("price")
    val CURRENCY = stringPreferencesKey("currency")
    val WATTS = intPreferencesKey("avg_watts")
    val LOG = booleanPreferencesKey("log_commands")
    val DEVICE = stringPreferencesKey("device")
    val SLEEP_ENDS = longPreferencesKey("sleep_ends")
    val TIMER_OFF = longPreferencesKey("timer_off_at")
    val TIMER_ON = longPreferencesKey("timer_on_at")
    val C_POWER = booleanPreferencesKey("c_power")
    val C_TEMP = floatPreferencesKey("c_temp")
    val C_ROOM = floatPreferencesKey("c_room")
    val C_AT = longPreferencesKey("c_at")
}

fun Preferences.toCached(): CachedState? {
    val at = this[Keys.C_AT] ?: return null
    return CachedState(this[Keys.C_POWER] ?: false, this[Keys.C_TEMP] ?: 24f, this[Keys.C_ROOM], at, this[Keys.DEMO] ?: true)
}

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val ctx: Context) {
    val settings: Flow<AppSettings> = ctx.acPrefs.data.map { p ->
        AppSettings(
            demoMode = p[Keys.DEMO] ?: true,
            theme = runCatching { ThemeMode.valueOf(p[Keys.THEME] ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
            pricePerKwh = p[Keys.PRICE] ?: 0f,
            currency = p[Keys.CURRENCY] ?: "₹",
            avgWatts = p[Keys.WATTS] ?: 0,
            logCommands = p[Keys.LOG] ?: true,
            selectedDevice = p[Keys.DEVICE] ?: "",
            sleepEndsAt = p[Keys.SLEEP_ENDS] ?: 0L,
            timerOffAt = p[Keys.TIMER_OFF] ?: 0L,
            timerOnAt = p[Keys.TIMER_ON] ?: 0L
        )
    }
    suspend fun current(): AppSettings = settings.first()
    suspend fun <T> set(key: Preferences.Key<T>, value: T) { ctx.acPrefs.edit { it[key] = value } }

    suspend fun cache(s: AcState) {
        ctx.acPrefs.edit {
            it[Keys.C_POWER] = s.power; it[Keys.C_TEMP] = s.targetTemp; it[Keys.C_AT] = s.updatedAt
            val r = s.roomTemp
            if (r != null) it[Keys.C_ROOM] = r else it.remove(Keys.C_ROOM)
        }
    }
}
