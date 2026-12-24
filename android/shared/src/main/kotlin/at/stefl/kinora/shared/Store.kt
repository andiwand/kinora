package at.stefl.kinora.shared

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
import at.stefl.kinora.core.GearKind
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.PhaseSpan
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import kotlinx.coroutines.flow.Flow

/** One minute of everyday life, see [Minute]. */
@Entity(tableName = "minute", primaryKeys = ["minute", "source"])
data class MinuteRow(
    val minute: Long,
    val source: String,
    val steps: Int,
    val floors: Double,
    val metres: Double,
    val energy: Double,
    val heartRate: Int?,
) {
    fun toMinute() =
        Minute(
            minute,
            Source.of(source[0]) ?: Source.IMPORT,
            steps,
            floors,
            metres,
            energy,
            heartRate,
        )
}

fun Minute.toRow() =
    MinuteRow(minute, source.key.toString(), steps, floors, metres, energy, heartRate)

/** A stretch in which the watch believed its wearer to be asleep. */
@Entity(tableName = "asleep") data class AsleepRow(@PrimaryKey val start: Long, val stop: Long)

/** What one device captured. The samples are in a file with the name of the ID. */
@Entity(tableName = "recording", indices = [Index("workout")])
data class RecordingRow(
    @PrimaryKey val id: String,
    val source: String,
    val sport: String,
    val startedAt: Long,
    val durationMs: Long,
    val zone: String,
    val workout: String,
    /** On the watch: the phone has it. */
    val delivered: Boolean = false,
) {
    fun info() =
        RecordingInfo(
            id,
            Source.of(source[0]) ?: Source.IMPORT,
            Sport.valueOf(sport),
            startedAt,
            zone,
        )
}

/** A workout: what the user said about it, and the numbers calculated from its recordings. */
@Entity(tableName = "workout", indices = [Index("startedAt")])
data class WorkoutRow(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val sport: String,
    // Said by the user. Calculating again leaves it alone.
    val title: String? = null,
    val sportEdited: Boolean = false,
    val deleted: Boolean = false,
    /** The ID of the shoes or the bike. Empty: none, said by the user. Null: none was known. */
    val gear: String? = null,
    // Calculated.
    val durationMs: Long = 0,
    val movingMs: Long = 0,
    val metres: Double = 0.0,
    val climbed: Double? = null,
    val energy: Double? = null,
    val load: Double? = null,
    val heartRate: Int? = null,
    val highestHeartRate: Int? = null,
    val vo2max: Double? = null,
    val best1k: Long? = null,
    val best5k: Long? = null,
    /** The shape of the route for lists: "x,y x,y …" between 0 and 100. */
    val shape: String = "",
    /** The version of the method that calculated it. */
    val method: Int = 0,
) {
    val kind: Sport
        get() = Sport.valueOf(sport)
}

/** The main sleep that ended on [day], as days since 1970. */
@Entity(tableName = "night")
data class NightRow(
    @PrimaryKey val day: Long,
    val start: Long,
    val stop: Long,
    /** "from-to:PHASE" with a space between. */
    val phases: String,
    val lowestHeartRate: Int?,
    /** w: from the watch, i: from Health Connect, u: the user corrected the times. */
    val source: String,
) {
    fun toNight() =
        Night(
            start,
            stop,
            phases
                .split(' ')
                .filter { it.isNotEmpty() }
                .map {
                    val (span, phase) = it.split(':')
                    val (from, to) = span.split('-')
                    PhaseSpan(from.toLong(), to.toLong(), Phase.valueOf(phase))
                },
            lowestHeartRate,
        )
}

fun Night.toRow(day: Long, source: String) =
    NightRow(
        day,
        from,
        to,
        phases.joinToString(" ") { "${it.from}-${it.to}:${it.phase}" },
        lowestHeartRate,
        source,
    )

enum class BodyKind {
    WEIGHT,
    BODY_FAT,
    RESTING_HEART_RATE,
    VARIABILITY,
}

@Entity(tableName = "body", primaryKeys = ["kind", "time"])
data class BodyRow(val kind: String, val time: Long, val value: Double, val origin: String)

/** A walk or run that nobody started by hand. */
@Entity(tableName = "detected")
data class DetectedRow(
    /** Minutes since 1970. */
    @PrimaryKey val start: Long,
    val stop: Long,
    val sport: String,
    val steps: Int,
    val metres: Double,
    /** 0: not answered, 1: kept, 2: not a workout, 3: it was recorded after all. */
    val answer: Int = 0,
)

/** Shoes or a bike. The distance is the sum of its workouts, and is never stored. */
@Entity(tableName = "gear")
data class GearRow(
    @PrimaryKey val id: String,
    val kind: String,
    val name: String,
    /** Days since 1970. Workouts from then on get it by themselves. */
    val since: Long,
    /** What it had done before Kinora knew it. */
    val metresBefore: Double = 0.0,
    /** When to replace it, if the user knows better than what is usual. */
    val limitKm: Int? = null,
    /** The sports it is used for by default, with a space between. A sport has one at most. */
    val sports: String = "",
    val retired: Boolean = false,
) {
    val type: GearKind
        get() = GearKind.valueOf(kind)

    val defaults: Set<Sport>
        get() = sports.split(' ').filter { it.isNotEmpty() }.map(Sport::valueOf).toSet()
}

data class GearUse(val gear: String, val metres: Double, val workouts: Int)

@Dao
interface Store {
    @Upsert suspend fun putGear(row: GearRow)

    @Query("SELECT * FROM gear") suspend fun gear(): List<GearRow>

    @Query("SELECT * FROM gear ORDER BY retired, since DESC") fun watchGear(): Flow<List<GearRow>>

    @Query("DELETE FROM gear WHERE id = :id") suspend fun removeGear(id: String)

    @Query(
        "SELECT gear, SUM(metres) AS metres, COUNT(*) AS workouts FROM workout " +
            "WHERE deleted = 0 AND gear != '' GROUP BY gear"
    )
    fun watchGearUse(): Flow<List<GearUse>>

    @Query("UPDATE workout SET gear = '' WHERE gear = :id") suspend fun clearGear(id: String)

    @Query("UPDATE workout SET gear = :gear WHERE id = :id")
    suspend fun setGear(id: String, gear: String?)

    @Upsert suspend fun putMinutes(rows: List<MinuteRow>)

    @Query("SELECT * FROM minute WHERE minute >= :from AND minute < :to")
    suspend fun minutes(from: Long, to: Long): List<MinuteRow>

    @Query("SELECT * FROM minute WHERE minute >= :from AND minute < :to")
    fun watchMinutes(from: Long, to: Long): Flow<List<MinuteRow>>

    @Query("SELECT * FROM minute WHERE minute = :minute AND source = :source")
    suspend fun minute(minute: Long, source: String): MinuteRow?

    @Query("SELECT MIN(minute) FROM minute") suspend fun firstMinute(): Long?

    @Upsert suspend fun putAsleep(rows: List<AsleepRow>)

    @Query("SELECT * FROM asleep WHERE stop >= :from ORDER BY start")
    suspend fun asleep(from: Long): List<AsleepRow>

    @Upsert suspend fun putRecording(row: RecordingRow)

    @Query("SELECT * FROM recording WHERE id = :id")
    suspend fun recording(id: String): RecordingRow?

    @Query("SELECT * FROM recording") suspend fun recordings(): List<RecordingRow>

    @Query("SELECT * FROM recording WHERE workout = :workout ORDER BY startedAt")
    suspend fun recordingsOf(workout: String): List<RecordingRow>

    @Query("SELECT * FROM recording WHERE startedAt > :from AND startedAt < :to")
    suspend fun recordingsBetween(from: Long, to: Long): List<RecordingRow>

    @Query("SELECT * FROM recording WHERE delivered = 0 ORDER BY startedAt")
    suspend fun undelivered(): List<RecordingRow>

    @Query("UPDATE recording SET workout = :to WHERE workout = :from")
    suspend fun moveRecordings(from: String, to: String)

    @Query("UPDATE recording SET workout = :workout WHERE id = :id")
    suspend fun moveRecording(id: String, workout: String)

    @Query("DELETE FROM workout WHERE id = :id") suspend fun removeWorkout(id: String)

    @Query("UPDATE workout SET method = 0") suspend fun outdateWorkouts()

    @Query("SELECT MAX(minute) FROM minute WHERE source = :source")
    suspend fun lastMinute(source: String): Long?

    @Query(
        "UPDATE detected SET answer = 3 WHERE answer = 0 AND start < :to AND stop > :from " +
            "AND sport != :except"
    )
    suspend fun withdrawDetected(from: Long, to: Long, except: String = "")

    @Query("UPDATE recording SET delivered = 1 WHERE id = :id") suspend fun setDelivered(id: String)

    @Upsert suspend fun putWorkout(row: WorkoutRow)

    @Query("SELECT * FROM workout WHERE id = :id") suspend fun workout(id: String): WorkoutRow?

    @Query("SELECT * FROM workout WHERE id = :id") fun watchWorkout(id: String): Flow<WorkoutRow?>

    @Query("SELECT * FROM workout WHERE deleted = 0 ORDER BY startedAt DESC")
    fun watchWorkouts(): Flow<List<WorkoutRow>>

    @Query("SELECT * FROM workout WHERE deleted = 0 ORDER BY startedAt DESC")
    suspend fun workouts(): List<WorkoutRow>

    @Query("UPDATE workout SET deleted = 1 WHERE id = :id") suspend fun deleteWorkout(id: String)

    @Query("SELECT id FROM workout WHERE deleted = 1") suspend fun deletedWorkouts(): List<String>

    @Query("UPDATE workout SET deleted = 0 WHERE deleted = 1") suspend fun restoreWorkouts(): Int

    @Query("UPDATE workout SET metres = :metres WHERE id = :id AND metres = 0")
    suspend fun setMetresIfNone(id: String, metres: Double)

    @Upsert suspend fun putNight(row: NightRow)

    @Query("SELECT * FROM night WHERE day = :day") suspend fun night(day: Long): NightRow?

    @Query("SELECT * FROM night ORDER BY day DESC LIMIT :count")
    fun watchNights(count: Int): Flow<List<NightRow>>

    @Upsert suspend fun putBody(rows: List<BodyRow>)

    @Query("SELECT * FROM body WHERE kind = :kind ORDER BY time DESC LIMIT :count")
    fun watchBody(kind: String, count: Int): Flow<List<BodyRow>>

    @Query("SELECT * FROM body WHERE kind = :kind ORDER BY time DESC LIMIT 1")
    suspend fun lastBody(kind: String): BodyRow?

    @Query("DELETE FROM body WHERE kind = :kind AND time = :time")
    suspend fun deleteBody(kind: String, time: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addDetected(row: DetectedRow)

    // A ride shorter than ten minutes may still go on after a stop, and is no workout yet.
    @Query("SELECT * FROM detected WHERE start < :to AND stop > :from AND stop - start >= 10")
    suspend fun detectedBetween(from: Long, to: Long): List<DetectedRow>

    @Query(
        "SELECT * FROM detected WHERE answer = 0 AND start >= :from AND stop - start >= 10 " +
            "ORDER BY start DESC"
    )
    fun watchOpenDetected(from: Long): Flow<List<DetectedRow>>

    @Query(
        "SELECT * FROM detected WHERE answer = 0 AND start >= :from AND stop <= :to " +
            "AND stop - start >= 10"
    )
    suspend fun openDetected(from: Long, to: Long): List<DetectedRow>

    @Query(
        "SELECT * FROM detected WHERE sport = 'RIDE' AND answer = 0 AND stop >= :after " +
            "ORDER BY start DESC LIMIT 1"
    )
    suspend fun openRide(after: Long): DetectedRow?

    @Query("SELECT metres FROM detected WHERE start = :start")
    suspend fun detectedMetres(start: Long): Double?

    @Query("UPDATE detected SET metres = :metres WHERE start = :start")
    suspend fun setDetectedMetres(start: Long, metres: Double)

    @Query("UPDATE detected SET stop = :stop WHERE start = :start")
    suspend fun extendDetected(start: Long, stop: Long)

    @Query("UPDATE detected SET answer = :answer WHERE start = :start")
    suspend fun answer(start: Long, answer: Int)
}

@Database(
    entities =
        [
            MinuteRow::class,
            AsleepRow::class,
            RecordingRow::class,
            WorkoutRow::class,
            NightRow::class,
            BodyRow::class,
            DetectedRow::class,
            GearRow::class,
        ],
    version = KinoraDatabase.VERSION,
)
abstract class KinoraDatabase : RoomDatabase() {
    abstract fun store(): Store

    companion object {
        const val NAME = "kinora.db"
        const val VERSION = 1

        fun open(context: Context, name: String = NAME): KinoraDatabase =
            Room.databaseBuilder(context.applicationContext, KinoraDatabase::class.java, name)
                .build()
    }
}
