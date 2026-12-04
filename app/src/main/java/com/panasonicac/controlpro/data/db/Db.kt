package com.panasonicac.controlpro.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val hour: Int, val minute: Int,
    val daysMask: Int, val enabled: Boolean = true,
    /** AcCommand.encodeAll(...) */ val commands: String,
    /** Fires once at the next matching time, then switches itself off. */
    @ColumnInfo(defaultValue = "0") val oneTime: Boolean = false
)

@Entity(tableName = "presets")
data class PresetEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val commands: String)

@Entity(tableName = "runtime")
data class RuntimeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startMs: Long, val endMs: Long?, val lastSeenMs: Long
)

/** category = COMMAND or AUTOMATION */
@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long, val category: String, val source: String, val message: String, val ok: Boolean
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, val paramA: Int, val paramB: Int, val enabled: Boolean = true
)

@Dao interface ScheduleDao {
    @Query("SELECT * FROM schedules ORDER BY hour, minute") fun observeAll(): Flow<List<ScheduleEntity>>
    @Query("SELECT * FROM schedules") suspend fun getAll(): List<ScheduleEntity>
    @Query("SELECT * FROM schedules WHERE id = :id") suspend fun get(id: Long): ScheduleEntity?
    @Upsert suspend fun upsert(e: ScheduleEntity): Long
    @Delete suspend fun delete(e: ScheduleEntity)
    @Query("DELETE FROM schedules") suspend fun clear()
}

@Dao interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY id") fun observeAll(): Flow<List<PresetEntity>>
    @Query("SELECT * FROM presets") suspend fun getAll(): List<PresetEntity>
    @Insert suspend fun insert(e: PresetEntity): Long
    @Upsert suspend fun upsert(e: PresetEntity): Long
    @Delete suspend fun delete(e: PresetEntity)
    @Query("DELETE FROM presets") suspend fun clear()
}

@Dao interface RuntimeDao {
    @Query("SELECT * FROM runtime WHERE endMs IS NULL ORDER BY id DESC LIMIT 1") suspend fun open(): RuntimeEntity?
    @Query("SELECT * FROM runtime WHERE endMs IS NULL OR endMs >= :since ORDER BY startMs")
    fun observeSince(since: Long): Flow<List<RuntimeEntity>>
    @Insert suspend fun insert(e: RuntimeEntity): Long
    @Update suspend fun update(e: RuntimeEntity)
    @Query("DELETE FROM runtime") suspend fun clear()
}

@Dao interface EventDao {
    @Query("SELECT * FROM events WHERE category = :cat ORDER BY ts DESC LIMIT :limit")
    fun observe(cat: String, limit: Int): Flow<List<EventEntity>>
    @Query("SELECT * FROM events ORDER BY ts DESC LIMIT :limit") suspend fun recent(limit: Int): List<EventEntity>
    @Insert suspend fun insert(e: EventEntity)
    @Query("DELETE FROM events") suspend fun clear()
    @Query("DELETE FROM events WHERE ts < :before") suspend fun prune(before: Long)
}

@Dao interface RuleDao {
    @Query("SELECT * FROM rules ORDER BY id") fun observeAll(): Flow<List<RuleEntity>>
    @Query("SELECT * FROM rules") suspend fun getAll(): List<RuleEntity>
    @Query("SELECT * FROM rules WHERE enabled = 1") suspend fun enabled(): List<RuleEntity>
    @Upsert suspend fun upsert(e: RuleEntity): Long
    @Delete suspend fun delete(e: RuleEntity)
    @Query("DELETE FROM rules") suspend fun clear()
}

@Database(
    entities = [ScheduleEntity::class, PresetEntity::class, RuntimeEntity::class, EventEntity::class, RuleEntity::class],
    version = 2, exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun schedules(): ScheduleDao
    abstract fun presets(): PresetDao
    abstract fun runtime(): RuntimeDao
    abstract fun events(): EventDao
    abstract fun rules(): RuleDao
}

/** v1 -> v2: one-time schedules. Keeps all existing data. */
val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE schedules ADD COLUMN oneTime INTEGER NOT NULL DEFAULT 0")
    }
}
