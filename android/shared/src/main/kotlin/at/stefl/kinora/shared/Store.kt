package at.stefl.kinora.shared

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import at.stefl.kinora.core.GearKind
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.PhaseSpan
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.believes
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
    /** The distance without a route: from the step counter, or typed in. */
    val metres: Double? = null,
    // What the user had said about the workout that began with this recording, before it was joined
    // with another one. It comes back when they are taken apart.
    val saidTitle: String? = null,
    val saidSport: String? = null,
    val saidGear: String? = null,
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
    /** The moving time of the parts whose distance is known. */
    @ColumnInfo(defaultValue = "0") val measuredMs: Long = 0,
    /** Steps per minute. This and the next three are averages while moving. */
    val cadence: Double? = null,
    /** Metres. */
    val stepLength: Double? = null,
    /** Milliseconds on the ground in one step. */
    val contact: Double? = null,
    /** Metres up and down in one step. */
    val bounce: Double? = null,
) {
    val kind: Sport
        get() = Sport.valueOf(sport)

    /** Metres per second while moving, or null when it isn't known. */
    val speed: Double?
        get() = if (metres > 0 && measuredMs > 0) metres / (measuredMs / 1000.0) else null

    /** The same for comparing workouts: null also when it can't be the speed of this sport. */
    val steadySpeed: Double?
        get() = speed?.takeIf { kind.believes(it) }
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
    /** Breaths per minute at night. */
    BREATHING,
    /** Percent, the average of a night. */
    OXYGEN,
    /** Degrees Celsius on the wrist at night. */
    SKIN_TEMPERATURE,
    /** Minutes of one body response that Google noticed. Only from an import. */
    STRESS,
    /** What is usual for a day while awake and still, in beats per minute. */
    STILL_HEART,
    /** Minutes of a day with a heart clearly faster than usual, though nobody moved. */
    RAISED_HEART,
    /** The user didn't feel well on that day. The value says nothing. */
    UNWELL,
}

@Entity(tableName = "body", primaryKeys = ["kind", "time"])
data class BodyRow(val kind: String, val time: Long, val value: Double, val origin: String)

/** The weather and the place at a time. What nobody knows is null. */
@Entity(tableName = "surroundings")
data class SurroundingsRow(
    @PrimaryKey val time: Long,
    val celsius: Double? = null,
    val feelsLike: Double? = null,
    /** Percent. */
    val humidity: Double? = null,
    /** Metres per second. */
    val wind: Double? = null,
    /** See kindOf in core. */
    val code: Int? = null,
    /** A town, and nothing more exact. */
    val place: String? = null,
    val origin: String,
)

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
) {
    val startedAt: Long
        get() = start * 60_000

    val durationMs: Long
        get() = (stop - start) * 60_000
}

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

/** Something eaten or drunk, as the user wrote it down. Unknown is null, and never zero. */
@Entity(tableName = "food", indices = [Index("day")])
data class FoodRow(
    @PrimaryKey val id: String,
    /** Days since 1970. */
    val day: Long,
    val time: Long,
    val name: String,
    val kcal: Double,
    /** Grams. */
    val protein: Double? = null,
    val carbs: Double? = null,
    val fat: Double? = null,
)

/** A training plan. The text is all of it, see spec/plan.md. */
@Entity(tableName = "plan")
data class PlanRow(
    @PrimaryKey val id: String,
    val text: String,
    /** The Monday of its first week, as days since 1970. */
    val start: Long,
    /** Only one is followed at a time. */
    val active: Boolean = true,
)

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

    @Upsert suspend fun putFood(row: FoodRow)

    @Query("SELECT * FROM food WHERE id = :id") suspend fun food(id: String): FoodRow?

    @Query("DELETE FROM food WHERE id = :id") suspend fun removeFood(id: String)

    @Query("SELECT * FROM food WHERE day >= :from AND day <= :to ORDER BY time")
    fun watchFood(from: Long, to: Long): Flow<List<FoodRow>>

    /** What was eaten before, the latest of each name first. */
    @Query(
        "SELECT * FROM food WHERE time IN (SELECT MAX(time) FROM food GROUP BY name) " +
            "ORDER BY time DESC LIMIT 200"
    )
    suspend fun knownFood(): List<FoodRow>

    @Upsert suspend fun putPlan(row: PlanRow)

    @Query("SELECT * FROM plan") suspend fun plans(): List<PlanRow>

    @Query("SELECT * FROM plan ORDER BY active DESC, start DESC")
    fun watchPlans(): Flow<List<PlanRow>>

    @Query("UPDATE plan SET active = (id = :id)") suspend fun followPlan(id: String)

    @Query("DELETE FROM plan WHERE id = :id") suspend fun removePlan(id: String)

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

    @Query("UPDATE recording SET metres = :metres WHERE id = :id")
    suspend fun setRecordedMetres(id: String, metres: Double?)

    @Query(
        "UPDATE recording SET saidTitle = :title, saidSport = :sport, saidGear = :gear " +
            "WHERE id = :id"
    )
    suspend fun setSaid(id: String, title: String?, sport: String?, gear: String?)

    @Query("UPDATE recording SET delivered = 1 WHERE id = :id") suspend fun setDelivered(id: String)

    @Upsert suspend fun putWorkout(row: WorkoutRow)

    /** Above 220 it is a slip of the sensor and not a heart. */
    @Query(
        "SELECT MAX(highestHeartRate) FROM workout WHERE deleted = 0 AND startedAt > :from " +
            "AND highestHeartRate <= 220"
    )
    suspend fun highestHeartRate(from: Long): Int?

    @Query("SELECT * FROM workout WHERE id = :id") suspend fun workout(id: String): WorkoutRow?

    @Query("SELECT * FROM workout WHERE id = :id") fun watchWorkout(id: String): Flow<WorkoutRow?>

    @Query("SELECT * FROM workout WHERE deleted = 0 ORDER BY startedAt DESC")
    fun watchWorkouts(): Flow<List<WorkoutRow>>

    @Query("SELECT * FROM workout WHERE deleted = 0 ORDER BY startedAt DESC")
    suspend fun workouts(): List<WorkoutRow>

    @Query("UPDATE workout SET deleted = 1 WHERE id = :id") suspend fun deleteWorkout(id: String)

    @Query("SELECT id FROM workout WHERE deleted = 1") suspend fun deletedWorkouts(): List<String>

    @Query("UPDATE workout SET deleted = 0 WHERE deleted = 1") suspend fun restoreWorkouts(): Int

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

    @Query("SELECT * FROM body WHERE kind = :kind AND time >= :from AND time < :to ORDER BY time")
    suspend fun bodyBetween(kind: String, from: Long, to: Long): List<BodyRow>

    /** What the readiness is made of. */
    @Query(
        "SELECT * FROM body WHERE time >= :from AND kind IN ('VARIABILITY', " +
            "'RESTING_HEART_RATE', 'BREATHING', 'SKIN_TEMPERATURE', 'OXYGEN', 'UNWELL')"
    )
    fun watchSigns(from: Long): Flow<List<BodyRow>>

    @Query("SELECT * FROM night WHERE day >= :from")
    fun watchNightsFrom(from: Long): Flow<List<NightRow>>

    @Upsert suspend fun putSurroundings(rows: List<SurroundingsRow>)

    @Query("SELECT * FROM surroundings WHERE time >= :from AND time <= :to")
    suspend fun surroundings(from: Long, to: Long): List<SurroundingsRow>

    /** The workouts that a device of the user recorded, and not only another service. */
    @Query("SELECT DISTINCT workout FROM recording WHERE source != 'i'")
    suspend fun ownWorkouts(): List<String>

    @Upsert suspend fun putDetected(row: DetectedRow)

    @Query("DELETE FROM detected WHERE start = :start") suspend fun removeDetected(start: Long)

    @Query("SELECT * FROM detected WHERE start = :start")
    suspend fun detected(start: Long): DetectedRow?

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
            FoodRow::class,
            PlanRow::class,
            SurroundingsRow::class,
        ],
    version = KinoraDatabase.VERSION,
)
abstract class KinoraDatabase : RoomDatabase() {
    abstract fun store(): Store

    companion object {
        const val NAME = "kinora.db"
        const val VERSION = 4

        /**
         * The distance of a workout without a route was only in its calculated row. It moves to the
         * recording it belongs to.
         */
        private val SECOND =
            object : Migration(1, 2) {
                override fun migrate(connection: SQLiteConnection) {
                    for (sql in
                        listOf(
                            "ALTER TABLE recording ADD COLUMN metres REAL",
                            "ALTER TABLE recording ADD COLUMN saidTitle TEXT",
                            "ALTER TABLE recording ADD COLUMN saidSport TEXT",
                            "ALTER TABLE recording ADD COLUMN saidGear TEXT",
                            "ALTER TABLE workout ADD COLUMN measuredMs INTEGER NOT NULL DEFAULT 0",
                            "UPDATE recording SET metres = (SELECT metres FROM detected WHERE " +
                                "start = recording.startedAt / 60000 AND metres > 0) " +
                                "WHERE id LIKE '${RecordingInfo.NOTICED}%'",
                            // Typed in, or the same as above.
                            "UPDATE recording SET metres = (SELECT metres FROM workout WHERE " +
                                "id = recording.workout) WHERE workout IN (SELECT w.id FROM " +
                                "workout w JOIN recording r ON r.workout = w.id WHERE " +
                                "w.shape = '' AND w.metres > 0 GROUP BY w.id HAVING COUNT(*) = 1)",
                            "UPDATE recording SET metres = (SELECT metres FROM workout WHERE " +
                                "id = recording.workout) WHERE id IN (SELECT MIN(r.id) FROM " +
                                "workout w JOIN recording r ON r.workout = w.id WHERE " +
                                "w.shape = '' AND w.metres > 0 GROUP BY w.id HAVING " +
                                "COUNT(*) > 1 AND COUNT(r.metres) = 0)",
                        )) connection.execSQL(sql)
                }
            }

        /** The running form of a workout, food and training plans. */
        private val THIRD =
            object : Migration(2, 3) {
                override fun migrate(connection: SQLiteConnection) {
                    for (sql in
                        listOf(
                            "ALTER TABLE workout ADD COLUMN cadence REAL",
                            "ALTER TABLE workout ADD COLUMN stepLength REAL",
                            "ALTER TABLE workout ADD COLUMN contact REAL",
                            "ALTER TABLE workout ADD COLUMN bounce REAL",
                            "CREATE TABLE IF NOT EXISTS food (id TEXT NOT NULL, day INTEGER NOT " +
                                "NULL, time INTEGER NOT NULL, name TEXT NOT NULL, kcal REAL NOT " +
                                "NULL, protein REAL, carbs REAL, fat REAL, PRIMARY KEY(id))",
                            "CREATE INDEX IF NOT EXISTS index_food_day ON food (day)",
                            "CREATE TABLE IF NOT EXISTS plan (id TEXT NOT NULL, text TEXT NOT " +
                                "NULL, start INTEGER NOT NULL, active INTEGER NOT NULL, " +
                                "PRIMARY KEY(id))",
                        )) connection.execSQL(sql)
                }
            }

        /** The weather and the place of workouts. */
        private val FOURTH =
            object : Migration(3, 4) {
                override fun migrate(connection: SQLiteConnection) =
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS surroundings (time INTEGER NOT NULL, " +
                            "celsius REAL, feelsLike REAL, humidity REAL, wind REAL, " +
                            "code INTEGER, place TEXT, origin TEXT NOT NULL, PRIMARY KEY(time))"
                    )
            }

        fun open(context: Context, name: String = NAME): KinoraDatabase =
            Room.databaseBuilder(context.applicationContext, KinoraDatabase::class.java, name)
                .addMigrations(SECOND, THIRD, FOURTH)
                .build()
    }
}
