package com.panasonicac.controlpro.data

import com.panasonicac.controlpro.data.db.*
import com.panasonicac.controlpro.data.settings.Keys
import com.panasonicac.controlpro.data.settings.SettingsStore
import com.panasonicac.controlpro.work.PollManager
import com.panasonicac.controlpro.work.ScheduleManager
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** JSON export/import. Never contains your MirAIe login or tokens. */
@Singleton
class BackupManager @Inject constructor(
    private val db: AppDatabase, private val settings: SettingsStore,
    private val schedules: ScheduleManager, private val poll: PollManager
) {
    suspend fun export(): String {
        val st = settings.current()
        return JSONObject()
            .put("version", 1)
            .put("settings", JSONObject().put("price", st.pricePerKwh.toDouble()).put("currency", st.currency)
                .put("watts", st.avgWatts).put("logCommands", st.logCommands))
            .put("schedules", JSONArray().apply { db.schedules().getAll().forEach {
                put(JSONObject().put("name", it.name).put("hour", it.hour).put("minute", it.minute)
                    .put("days", it.daysMask).put("enabled", it.enabled).put("commands", it.commands).put("oneTime", it.oneTime)) } })
            .put("presets", JSONArray().apply { db.presets().getAll().forEach {
                put(JSONObject().put("name", it.name).put("commands", it.commands)) } })
            .put("rules", JSONArray().apply { db.rules().getAll().forEach {
                put(JSONObject().put("type", it.type).put("a", it.paramA).put("b", it.paramB).put("enabled", it.enabled)) } })
            .put("events", JSONArray().apply { db.events().recent(500).forEach {
                put(JSONObject().put("ts", it.ts).put("category", it.category).put("source", it.source)
                    .put("message", it.message).put("ok", it.ok)) } })
            .toString(2)
    }

    suspend fun import(text: String) {
        val j = JSONObject(text)
        j.optJSONObject("settings")?.let {
            settings.set(Keys.PRICE, it.optDouble("price", 0.0).toFloat()); settings.set(Keys.CURRENCY, it.optString("currency", "₹"))
            settings.set(Keys.WATTS, it.optInt("watts", 0)); settings.set(Keys.LOG, it.optBoolean("logCommands", true))
        }
        schedules.let { m -> db.schedules().getAll().forEach { m.cancel(it.id) } }
        db.schedules().clear(); db.presets().clear(); db.rules().clear()
        j.optJSONArray("schedules")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let {
            db.schedules().upsert(ScheduleEntity(name = it.getString("name"), hour = it.getInt("hour"), minute = it.getInt("minute"),
                daysMask = it.getInt("days"), enabled = it.optBoolean("enabled", true), commands = it.getString("commands"), oneTime = it.optBoolean("oneTime", false))) } }
        j.optJSONArray("presets")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let {
            db.presets().insert(PresetEntity(name = it.getString("name"), commands = it.getString("commands"))) } }
        j.optJSONArray("rules")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let {
            db.rules().upsert(RuleEntity(type = it.getString("type"), paramA = it.getInt("a"), paramB = it.getInt("b"), enabled = it.optBoolean("enabled", true))) } }
        schedules.rescheduleAll(); poll.sync()
    }

    suspend fun clearAll() {
        db.schedules().getAll().forEach { schedules.cancel(it.id) }
        db.schedules().clear(); db.presets().clear(); db.rules().clear(); db.events().clear(); db.runtime().clear()
        poll.sync()
    }
}
