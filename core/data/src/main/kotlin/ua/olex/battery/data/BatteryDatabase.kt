package ua.olex.battery.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import ua.olex.battery.model.BatteryState
import ua.olex.battery.model.PlugType
import ua.olex.battery.model.Sample

@Entity(tableName = "chargers", indices = [Index(value = ["name"], unique = true)])
data class ChargerRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    tableName = "charge_sessions",
    foreignKeys = [ForeignKey(
        entity = ChargerRow::class, parentColumns = ["id"], childColumns = ["chargerId"], onDelete = ForeignKey.SET_NULL,
    )],
    indices = [Index("chargerId"), Index("startedAt")],
)
data class SessionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val startLevel: Int?,
    val plug: PlugType,
    val chargerId: Long? = null,
    val endedAt: Long? = null,
    val endLevel: Int? = null,
)

@Entity(
    tableName = "samples",
    foreignKeys = [ForeignKey(
        entity = SessionRow::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["sessionId", "timeMs"], unique = true)],
)
data class SampleRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timeMs: Long,
    val level: Int?,
    val counterUah: Long?,
    val currentUa: Int?,
    val voltageMv: Int?,
    val temperatureC: Double?,
    val state: BatteryState,
    val plug: PlugType,
    val rawCurrentUa: Int?,
) {
    fun toSample() = Sample(timeMs, level, counterUah, currentUa, voltageMv, temperatureC, state, plug, rawCurrentUa)

    companion object {
        fun from(sessionId: Long, sample: Sample) = with(sample) {
            SampleRow(0, sessionId, timeMs, level, counterUah, currentUa, voltageMv, temperatureC, state, plug, rawCurrentUa)
        }
    }
}

data class ExportRow(
    val id: Long,
    val sessionId: Long,
    val charger: String?,
    val timeMs: Long,
    val level: Int?,
    val counterUah: Long?,
    val currentUa: Int?,
    val voltageMv: Int?,
    val temperatureC: Double?,
    val state: BatteryState,
    val plug: PlugType,
)

data class SessionStats(
    val sessionId: Long,
    val peakWatts: Double?,
    val peakTemperatureC: Double?,
    val energyWh: Double?,
    val sampledMs: Long?,
    val firstCounter: Long?,
    val lastCounter: Long?,
    val lastLevel: Int? = null,
    val maxLevel: Int? = null,
)

@Dao
interface BatteryDao {
    @Insert suspend fun insertSession(session: SessionRow): Long
    @Update suspend fun updateSession(session: SessionRow)

    @Query("UPDATE charge_sessions SET chargerId = :chargerId WHERE id = :sessionId")
    suspend fun setCharger(sessionId: Long, chargerId: Long?)
    @Insert suspend fun insertSample(sample: SampleRow)
    @Insert suspend fun insertCharger(charger: ChargerRow): Long

    @Query("SELECT * FROM charge_sessions ORDER BY startedAt DESC")
    fun sessions(): Flow<List<SessionRow>>

    @Query(
        """WITH points AS (
            SELECT sessionId, timeMs, temperatureC, counterUah, level,
                CASE WHEN currentUa >= 0 THEN currentUa * voltageMv / 1000000000.0 END AS watts
            FROM samples
        ), intervals AS (
            SELECT *, timeMs - lag(timeMs) OVER w AS duration, lag(watts) OVER w AS previousWatts,
                first_value(counterUah) OVER w AS firstCounter,
                last_value(level) OVER (w ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING) AS lastLevel,
                last_value(counterUah) OVER (w ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING) AS lastCounter
            FROM points WINDOW w AS (PARTITION BY sessionId ORDER BY timeMs)
        )
        SELECT sessionId, max(watts) AS peakWatts, max(temperatureC) AS peakTemperatureC,
            sum(CASE WHEN duration BETWEEN 1 AND 60000 THEN (watts + previousWatts) * duration / 7200000.0 END) AS energyWh,
            sum(CASE WHEN duration BETWEEN 1 AND 60000 AND watts IS NOT NULL AND previousWatts IS NOT NULL THEN duration END) AS sampledMs,
            max(firstCounter) AS firstCounter, max(lastCounter) AS lastCounter, max(lastLevel) AS lastLevel, max(level) AS maxLevel
        FROM intervals GROUP BY sessionId""",
    )
    fun statistics(): Flow<List<SessionStats>>

    @Query("""SELECT id FROM charge_sessions
        WHERE endedAt IS NOT NULL AND endLevel - startLevel > 30 ORDER BY startedAt DESC, id DESC""")
    fun capacityCandidates(): Flow<List<Long>>

    @Query("SELECT * FROM charge_sessions ORDER BY startedAt DESC, id DESC LIMIT 1")
    suspend fun latestSession(): SessionRow?

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timeMs")
    fun samples(sessionId: Long): Flow<List<SampleRow>>

    // At the normal cadence 1,440 points cover 12 hours, even for an overnight charge.
    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timeMs LIMIT 1440")
    suspend fun comparisonSamples(sessionId: Long): List<SampleRow>

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timeMs DESC LIMIT 1")
    suspend fun lastSample(sessionId: Long): SampleRow?

    @Query("SELECT * FROM chargers ORDER BY name COLLATE NOCASE")
    fun chargers(): Flow<List<ChargerRow>>

    @Query("SELECT * FROM chargers WHERE name = :name LIMIT 1")
    suspend fun charger(name: String): ChargerRow?

    @Query("DELETE FROM charge_sessions WHERE endedAt < :cutoff")
    suspend fun prune(cutoff: Long)

    @Query("SELECT max(id) FROM samples")
    suspend fun lastExportId(): Long?

    @Query(
        """SELECT p.id, p.sessionId, c.name AS charger, p.timeMs, p.level, p.counterUah,
           p.currentUa, p.voltageMv, p.temperatureC, p.state, p.plug
           FROM samples AS p JOIN charge_sessions AS s ON p.sessionId = s.id
           LEFT JOIN chargers AS c ON s.chargerId = c.id
           WHERE p.id > :after AND p.id <= :through ORDER BY p.id LIMIT :batchSize""",
    )
    suspend fun exportPage(after: Long, through: Long, batchSize: Int): List<ExportRow>
}

@Database(entities = [SessionRow::class, SampleRow::class, ChargerRow::class], version = 1, exportSchema = true)
abstract class BatteryDatabase : RoomDatabase() {
    abstract fun readings(): BatteryDao

    suspend fun nameCharger(sessionId: Long, label: String) = withTransaction {
        val dao = readings()
        val name = label.trim().take(80)
        val chargerId = name.takeIf(String::isNotEmpty)?.let {
            dao.charger(it)?.id ?: dao.insertCharger(ChargerRow(name = it))
        }
        dao.setCharger(sessionId, chargerId)
    }

    companion object {
        fun open(context: Context): BatteryDatabase =
            Room.databaseBuilder(context.applicationContext, BatteryDatabase::class.java, "battery.db").build()
    }
}
