package com.spark.optimizer.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "game_profile")
data class GameProfile(
    @PrimaryKey val packageName: String,
    val addedByUser: Boolean = false,
    val hidden: Boolean = false,
    val mode: String = "BALANCED",
    /** Comma separated TweakId names. Null means the mode's defaults. */
    val tweaks: String? = null,
    val lastPlayedAt: Long? = null,
)

@Entity(tableName = "session", indices = [Index("startedAt")])
data class SessionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val label: String,
    val mode: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val lastSeenAt: Long = startedAt,
    val endReason: String? = null,
    val averageFps: Float? = null,
    val lowestFps: Float? = null,
    val fpsSamples: Int = 0,
    val batteryStart: Int? = null,
    val batteryEnd: Int? = null,
    val peakThermal: Int? = null,
    val peakBatteryCelsius: Float? = null,
)

@Entity(tableName = "change", indices = [Index("sessionId"), Index("state")])
data class ChangeRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long?,
    val tweak: String,
    val target: String,
    val previous: String?,
    val desired: String,
    val state: String,
    val note: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "thermal_sample")
data class ThermalSample(
    @PrimaryKey val at: Long,
    val batteryCelsius: Float?,
    val status: Int?,
)

@Dao
interface ProfileDao {
    @Query("SELECT * FROM game_profile") fun all(): Flow<List<GameProfile>>
    @Query("SELECT * FROM game_profile WHERE packageName = :pkg") suspend fun find(pkg: String): GameProfile?
    @Upsert suspend fun save(profile: GameProfile)
}

@Dao
interface SessionDao {
    @Insert suspend fun insert(row: SessionRow): Long
    @Query("SELECT * FROM session WHERE id = :id") suspend fun find(id: Long): SessionRow?
    @androidx.room.Update suspend fun update(row: SessionRow)
    @Query("SELECT * FROM session WHERE endedAt IS NULL ORDER BY startedAt DESC") suspend fun open(): List<SessionRow>
    @Query("SELECT * FROM session WHERE endedAt IS NOT NULL ORDER BY startedAt DESC LIMIT 200") fun history(): Flow<List<SessionRow>>
    @Query("DELETE FROM session WHERE endedAt IS NOT NULL") suspend fun clearHistory()
}

@Dao
interface ChangeDao {
    @Insert suspend fun insert(row: ChangeRow): Long
    @Query("UPDATE `change` SET state = :state, note = :note, updatedAt = :at WHERE id = :id")
    suspend fun update(id: Long, state: String, note: String, at: Long)
    @Query("SELECT * FROM `change` WHERE state IN ('PENDING','APPLIED','RESTORE_FAILED') AND (:session IS NULL OR sessionId = :session) ORDER BY id")
    suspend fun outstanding(session: Long?): List<ChangeRow>
    @Query("SELECT * FROM `change` WHERE state IN ('PENDING','APPLIED','RESTORE_FAILED') ORDER BY id")
    fun outstandingFlow(): Flow<List<ChangeRow>>
    @Query("SELECT * FROM `change` ORDER BY id DESC LIMIT 300") fun recent(): Flow<List<ChangeRow>>
    @Query("DELETE FROM `change` WHERE state NOT IN ('PENDING','APPLIED','RESTORE_FAILED')") suspend fun clearFinished()
}

@Dao
interface ThermalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(sample: ThermalSample)
    @Query("SELECT * FROM thermal_sample WHERE at >= :since ORDER BY at") fun since(since: Long): Flow<List<ThermalSample>>
    @Query("DELETE FROM thermal_sample WHERE at < :before") suspend fun prune(before: Long)
}

@Database(
    entities = [GameProfile::class, SessionRow::class, ChangeRow::class, ThermalSample::class],
    version = 1,
)
abstract class SparkDatabase : RoomDatabase() {
    abstract fun profiles(): ProfileDao
    abstract fun sessions(): SessionDao
    abstract fun changes(): ChangeDao
    abstract fun thermal(): ThermalDao

    companion object {
        fun open(context: Context) = Room.databaseBuilder(context, SparkDatabase::class.java, "spark.db").build()
    }
}
