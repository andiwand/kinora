package at.stefl.kinora

import android.content.Context
import android.os.RemoteException
import android.util.Log
import androidx.core.content.edit
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.PhaseSpan
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.BodyKind
import at.stefl.kinora.shared.BodyRow
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.toRow
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/**
 * Health Connect is a door, not our storage: weight, variability and nights of other apps come in,
 * our workouts and weights go out. What we wrote ourselves is never read back.
 */
class HealthDoor(private val context: Context) {
    val available
        get() = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val library = Library.of(context)

    private val measuresSkin
        get() =
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    suspend fun allowed(): Set<String> = client.permissionController.getGrantedPermissions()

    /** Somebody allowed Health Connect before Kinora could read the values of the night. */
    suspend fun couldReadMore(): Boolean {
        var more = false
        if (available)
            quietly("permissions") {
                more = allowed().none { it in setOf(READ_BREATHING, READ_OXYGEN, READ_SKIN) }
            }
        return more
    }

    /**
     * Whatever Health Connect answers, the app goes on. It may be updating, refuse a permission
     * taken back a moment ago, or not like a value.
     */
    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: RemoteException) {
            Log.w("Kinora", "Health Connect: $what", e)
        } catch (e: IOException) {
            Log.w("Kinora", "Health Connect: $what", e)
        } catch (e: SecurityException) {
            Log.w("Kinora", "Health Connect: $what", e)
        } catch (e: IllegalArgumentException) {
            Log.w("Kinora", "Health Connect: $what", e)
        } catch (e: IllegalStateException) {
            // Being cancelled is one of these too, and has to get through.
            if (e is CancellationException) throw e
            // Too many requests in a short time. The next round gets the rest.
            Log.w("Kinora", "Health Connect: $what", e)
        }
    }

    /** Reads and writes what the user allowed. Doing it twice changes nothing. */
    suspend fun exchange(days: Long = 30) {
        if (!available) return
        quietly("exchange") {
            val allowed = allowed()
            // Whole days, or the values of an evening would stand for all of the first one.
            val since =
                LocalDate.now().minusDays(days).atStartOfDay(ZoneId.systemDefault()).toInstant()
            if (READ_WEIGHT in allowed)
                body(
                    BodyKind.WEIGHT,
                    foreign<WeightRecord>(since).map { it.time to it.weight.inKilograms },
                )
            if (READ_FAT in allowed)
                body(
                    BodyKind.BODY_FAT,
                    foreign<BodyFatRecord>(since).map { it.time to it.percentage.value },
                )
            if (READ_VARIABILITY in allowed)
                body(
                    BodyKind.VARIABILITY,
                    daily(
                        foreign<HeartRateVariabilityRmssdRecord>(since).map {
                            it.time to it.heartRateVariabilityMillis
                        },
                        since,
                    ),
                )
            if (READ_BREATHING in allowed)
                body(
                    BodyKind.BREATHING,
                    daily(foreign<RespiratoryRateRecord>(since).map { it.time to it.rate }, since),
                )
            if (READ_OXYGEN in allowed)
                body(
                    BodyKind.OXYGEN,
                    daily(
                        foreign<OxygenSaturationRecord>(since).map {
                            it.time to it.percentage.value
                        },
                        since,
                    ),
                )
            if (READ_SKIN in allowed && measuresSkin)
                body(
                    BodyKind.SKIN_TEMPERATURE,
                    daily(
                        foreign<SkinTemperatureRecord>(since).mapNotNull { record ->
                            // Without the baseline there are only differences to something unknown.
                            val base = record.baseline?.inCelsius ?: return@mapNotNull null
                            val change =
                                record.deltas.map { it.delta.inCelsius }.ifEmpty { listOf(0.0) }
                            record.endTime to base + change.average()
                        },
                        since,
                    ),
                )
            if (READ_SLEEP in allowed) nights(foreign<SleepSessionRecord>(since), since)
            if (WRITE_EXERCISE in allowed) give(since, allowed)
        }
    }

    /**
     * Health Connect only takes a record again when its version is higher. So we remember what we
     * gave, and give it again with a new version when it changed. What was deleted here goes there
     * too.
     */
    private suspend fun give(since: Instant, allowed: Set<String>) {
        val given = context.getSharedPreferences("health", Context.MODE_PRIVATE)
        val workouts = library.store.workouts()
        val own = library.store.ownWorkouts().toSet()
        // What was given once is kept up to date, however old it is. What came from another
        // service stays there: it would only be there twice.
        for (row in
            workouts.filter {
                it.startedAt >= since.toEpochMilli() && it.id in own || given.contains(it.id)
            }) {
            // The way of calculating may change without changing a number.
            val content = "${row.copy(method = 0)} ${allowed.sorted()}".hashCode()
            if (given.contains(row.id) && given.getInt(row.id, 0) == content) continue
            quietly("workout") {
                write(row, allowed, System.currentTimeMillis())
                given.edit { putInt(row.id, content) }
            }
        }
        for (id in given.all.keys - workouts.map { it.id }.toSet()) {
            quietly("deleting") {
                client.deleteRecords(
                    ExerciseSessionRecord::class,
                    emptyList(),
                    listOf("$id-session"),
                )
                dropDistance(id, allowed)
                dropHeart(id, allowed)
                given.edit { remove(id) }
            }
        }
    }

    private suspend fun dropDistance(id: String, allowed: Set<String>) {
        if (WRITE_DISTANCE in allowed)
            client.deleteRecords(DistanceRecord::class, emptyList(), listOf("$id-distance"))
    }

    private suspend fun dropHeart(id: String, allowed: Set<String>) {
        if (WRITE_HEART in allowed)
            client.deleteRecords(HeartRateRecord::class, emptyList(), listOf("$id-heart"))
    }

    private suspend inline fun <reified T : Record> foreign(since: Instant): List<T> {
        val records = mutableListOf<T>()
        var page: String? = null
        do {
            val answer =
                client.readRecords(
                    ReadRecordsRequest(T::class, TimeRangeFilter.after(since), pageToken = page)
                )
            records +=
                answer.records.filter { it.metadata.dataOrigin.packageName != context.packageName }
            page = answer.pageToken
        } while (page != null)
        return records
    }

    /**
     * Other apps write many values a night. One a day is enough. Of the first day asked for some
     * may be missing, and half of them must not replace the value it already has.
     */
    private fun daily(
        values: List<Pair<Instant, Double>>,
        since: Instant,
    ): List<Pair<Instant, Double>> {
        val zone = ZoneId.systemDefault()
        return values
            .groupBy { it.first.atZone(zone).toLocalDate() }
            .filterKeys { it > since.atZone(zone).toLocalDate() }
            .map { (day, all) ->
                day.atStartOfDay(zone).toInstant() to all.map { it.second }.average()
            }
    }

    private suspend fun body(kind: BodyKind, values: List<Pair<Instant, Double>>) =
        library.store.putBody(
            values.map { (time, value) -> BodyRow(kind.name, time.toEpochMilli(), value, "health") }
        )

    private suspend fun nights(sessions: List<SleepSessionRecord>, since: Instant) {
        val zone = ZoneId.systemDefault()
        fun minute(time: Instant) = time.epochSecond / 60
        for ((day, all) in
            sessions.groupBy { it.endTime.atZone(zone).toLocalDate().toEpochDay() }) {
            // The night into the first day began before it, and only a nap may be left of it.
            if (day <= since.atZone(zone).toLocalDate().toEpochDay()) continue
            val longest = all.maxBy { it.endTime.epochSecond - it.startTime.epochSecond }
            val known = library.store.night(day)
            // Phases of others are better than ours, but times the user corrected stay.
            if (known?.source == "u") continue
            val phases =
                longest.stages.mapNotNull { stage ->
                    val phase =
                        when (stage.stage) {
                            SleepSessionRecord.STAGE_TYPE_DEEP -> Phase.DEEP
                            SleepSessionRecord.STAGE_TYPE_REM -> Phase.DREAM
                            SleepSessionRecord.STAGE_TYPE_LIGHT,
                            SleepSessionRecord.STAGE_TYPE_SLEEPING -> Phase.LIGHT
                            SleepSessionRecord.STAGE_TYPE_AWAKE,
                            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
                            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> Phase.AWAKE
                            else -> return@mapNotNull null
                        }
                    PhaseSpan(minute(stage.startTime), minute(stage.endTime), phase)
                }
            if (phases.isEmpty() && known != null) continue
            library.store.putNight(
                Night(
                        minute(longest.startTime),
                        minute(longest.endTime),
                        phases,
                        known?.lowestHeartRate,
                    )
                    .toRow(day, "i")
            )
        }
    }

    suspend fun writeWeight(time: Long, kilograms: Double) {
        if (!available || !library.settings.data.value.healthConnect) return
        val at = Instant.ofEpochMilli(time)
        quietly("weight") {
            if (WRITE_WEIGHT !in allowed()) return@quietly
            client.insertRecords(
                listOf(
                    WeightRecord(
                        at,
                        ZoneId.systemDefault().rules.getOffset(at),
                        Mass.kilograms(kilograms),
                        Metadata.manualEntry("weight-$time"),
                    )
                )
            )
        }
    }

    private suspend fun write(row: WorkoutRow, allowed: Set<String>, version: Long) {
        val start = Instant.ofEpochMilli(row.startedAt)
        val end = start.plusMillis(row.durationMs.coerceAtLeast(1000))
        val offset = ZoneId.systemDefault().rules.getOffset(start)
        fun metadata(part: String) =
            Metadata.unknownRecordingMethod("${row.id}-$part", clientRecordVersion = version)
        val records =
            mutableListOf<Record>(
                ExerciseSessionRecord(
                    startTime = start,
                    startZoneOffset = offset,
                    endTime = end,
                    endZoneOffset = offset,
                    metadata = metadata("session"),
                    exerciseType = row.kind.exerciseType(),
                    title = row.title,
                )
            )
        if (WRITE_DISTANCE in allowed && row.metres > 0)
            records +=
                DistanceRecord(
                    start,
                    offset,
                    end,
                    offset,
                    Length.meters(row.metres),
                    metadata("distance"),
                )
        if (WRITE_HEART in allowed) {
            val beats = library.result(row.id)?.moments.orEmpty().filter { it.heartRate != null }
            if (beats.isNotEmpty())
                records +=
                    HeartRateRecord(
                        start,
                        offset,
                        end,
                        offset,
                        beats.map {
                            HeartRateRecord.Sample(
                                start.plusMillis(it.timeMs),
                                it.heartRate!!.toLong(),
                            )
                        },
                        metadata("heart"),
                    )
        }
        // It may have had a distance or a heart rate before.
        if (records.none { it is DistanceRecord }) dropDistance(row.id, allowed)
        if (records.none { it is HeartRateRecord }) dropHeart(row.id, allowed)
        client.insertRecords(records)
    }

    private fun Sport.exerciseType() =
        when (this) {
            Sport.RUN -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            Sport.WALK -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            Sport.HIKE -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
            Sport.RIDE -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            Sport.STRENGTH -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            Sport.OTHER -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }

    companion object {
        private val READ_WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)
        private val READ_FAT = HealthPermission.getReadPermission(BodyFatRecord::class)
        private val READ_SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
        private val READ_VARIABILITY =
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        private val READ_BREATHING =
            HealthPermission.getReadPermission(RespiratoryRateRecord::class)
        private val READ_OXYGEN = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
        private val READ_SKIN = HealthPermission.getReadPermission(SkinTemperatureRecord::class)
        private val WRITE_WEIGHT = HealthPermission.getWritePermission(WeightRecord::class)
        private val WRITE_EXERCISE =
            HealthPermission.getWritePermission(ExerciseSessionRecord::class)
        private val WRITE_DISTANCE = HealthPermission.getWritePermission(DistanceRecord::class)
        private val WRITE_HEART = HealthPermission.getWritePermission(HeartRateRecord::class)
        val PERMISSIONS =
            setOf(
                READ_WEIGHT,
                READ_FAT,
                READ_SLEEP,
                READ_VARIABILITY,
                READ_BREATHING,
                READ_OXYGEN,
                READ_SKIN,
                WRITE_WEIGHT,
                WRITE_EXERCISE,
                WRITE_DISTANCE,
                WRITE_HEART,
            )
    }
}
