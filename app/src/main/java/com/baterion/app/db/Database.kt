package com.baterion.app.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "level_samples")
data class LevelSample(
    @PrimaryKey val time: Long,
    val level: Int,
    val screenOn: Boolean,
    val charging: Boolean
)

@Entity(tableName = "full_readings")
data class FullReadingEnt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val mah: Int
)

@Entity(tableName = "charge_sessions")
data class ChargeSessionEnt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    val end: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val maxWatts: Double,
    val maxTempC: Double,
    val estCapacityMah: Int?
)

@Entity(tableName = "use_sessions")
data class UseSessionEnt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    val end: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val screenOnMin: Long,
    val perHour: Double,
    val screenPerFullChargeMin: Long?
)

@Entity(tableName = "night_reports")
data class NightReportEnt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    val end: Long,
    val fromLevel: Int,
    val toLevel: Int,
    val perHour: Double
)

@Dao
interface BaterionDao {
    @Insert suspend fun insertSample(s: LevelSample)
    @Query("SELECT * FROM level_samples WHERE time >= :since ORDER BY time ASC")
    fun samplesSince(since: Long): Flow<List<LevelSample>>
    @Query("SELECT * FROM level_samples WHERE time >= :since ORDER BY time ASC")
    suspend fun samplesSinceOnce(since: Long): List<LevelSample>
    @Query("DELETE FROM level_samples WHERE time < :before")
    suspend fun pruneSamples(before: Long)

    @Insert suspend fun insertReading(r: FullReadingEnt)
    @Query("SELECT * FROM full_readings ORDER BY time DESC LIMIT 60")
    fun readings(): Flow<List<FullReadingEnt>>
    @Query("DELETE FROM full_readings")
    suspend fun clearReadings()

    @Insert suspend fun insertCharge(c: ChargeSessionEnt)
    @Query("SELECT * FROM charge_sessions ORDER BY start DESC LIMIT 60")
    fun chargeSessions(): Flow<List<ChargeSessionEnt>>
    @Query("SELECT * FROM charge_sessions ORDER BY start DESC LIMIT 60")
    suspend fun chargeSessionsOnce(): List<ChargeSessionEnt>
    @Query("SELECT * FROM night_reports ORDER BY start DESC LIMIT 30")
    suspend fun nightReportsOnce(): List<NightReportEnt>
    @Query("SELECT * FROM full_readings ORDER BY time DESC LIMIT 60")
    suspend fun readingsOnce(): List<FullReadingEnt>

    @Insert suspend fun insertUse(u: UseSessionEnt)
    @Query("SELECT * FROM use_sessions ORDER BY start DESC LIMIT 60")
    fun useSessions(): Flow<List<UseSessionEnt>>

    @Insert suspend fun insertNight(n: NightReportEnt)
    @Query("SELECT * FROM night_reports ORDER BY start DESC LIMIT 30")
    fun nightReports(): Flow<List<NightReportEnt>>
}

@Database(
    entities = [
        LevelSample::class, FullReadingEnt::class, ChargeSessionEnt::class,
        UseSessionEnt::class, NightReportEnt::class
    ],
    version = 1,
    exportSchema = false
)
abstract class BaterionDb : RoomDatabase() {
    abstract fun dao(): BaterionDao

    companion object {
        @Volatile private var instance: BaterionDb? = null
        fun get(context: Context): BaterionDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, BaterionDb::class.java, "baterion.db"
            ).fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}
