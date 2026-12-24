package at.stefl.kinora.shared

import android.annotation.SuppressLint
import android.content.Context
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Mark
import at.stefl.kinora.core.MarkType
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Recording
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.RecordingWriter
import at.stefl.kinora.core.Sample
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stream
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.core.analyse
import at.stefl.kinora.core.bestEffort
import at.stefl.kinora.core.day
import at.stefl.kinora.core.detect
import at.stefl.kinora.core.joinSleep
import at.stefl.kinora.core.merge
import at.stefl.kinora.core.night
import at.stefl.kinora.core.readRecording
import at.stefl.kinora.core.restingHeartRate
import at.stefl.kinora.core.sameWorkout
import at.stefl.kinora.core.vo2maxOf
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Raise it when a calculation changes: every workout is then calculated again. */
private const val METHOD = 1

fun LocalDate.firstMinute(zone: ZoneId = ZoneId.systemDefault()): Long =
    atStartOfDay(zone).toEpochSecond() / 60

fun nowMinute(): Long = System.currentTimeMillis() / 60_000

/**
 * Everything Kinora knows on this device: the raw files, the database and what is calculated from
 * them.
 */
class Library private constructor(context: Context) {
    private val context = context.applicationContext
    private val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
    private val lock = Mutex()
    private val database = KinoraDatabase.open(context)
    val store: Store = database.store()
    val settings = Settings.of(context)

    private fun file(id: String) = File(folder, "${id.replace(Regex("[^A-Za-z0-9-]"), "_")}.txt")

    /** Everything written so far reaches the main database file, so that it can be copied. */
    suspend fun settleDatabase() =
        withContext(Dispatchers.IO) {
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                it.moveToFirst()
            }
        }

    // Recording

    fun newRecording(sport: Sport, source: Source): RecordingInfo =
        RecordingInfo(
            UUID.randomUUID().toString(),
            source,
            sport,
            System.currentTimeMillis(),
            ZoneId.systemDefault().id,
        )

    fun writer(info: RecordingInfo): RecordingWriter =
        RecordingWriter(file(info.id).bufferedWriter(), info)

    suspend fun read(id: String): Recording? =
        withContext(Dispatchers.IO) {
            file(id).takeIf { it.exists() }?.reader()?.use(::readRecording)
        }

    fun open(id: String): InputStream = file(id).inputStream()

    /**
     * Takes in a file that ended, came from the other device or was imported. Doing it twice
     * changes nothing.
     */
    suspend fun add(id: String): String? = lock.withLock {
        store.recording(id)?.let {
            return@withLock it.workout
        }
        val recording = read(id) ?: return@withLock null
        val info = recording.info
        val duration = recording.durationMs
        val day = 24 * 3_600_000L
        val partner =
            store.recordingsBetween(info.startedAt - day, info.startedAt + day).firstOrNull {
                sameWorkout(info, duration, it.info(), it.durationMs)
            }
        val workout = partner?.workout ?: id
        store.putRecording(
            RecordingRow(
                id,
                info.source.key.toString(),
                info.sport.name,
                info.startedAt,
                duration,
                info.zone,
                workout,
            )
        )
        calculate(workout)
        workout
    }

    /** Stores a file received or imported and takes it in. */
    suspend fun receive(id: String, input: InputStream): String? {
        withContext(Dispatchers.IO) {
            val temporary = File(folder, "$id.part")
            temporary.outputStream().use { input.copyTo(it) }
            temporary.renameTo(file(id))
        }
        return add(id)
    }

    suspend fun import(recording: Recording): String? {
        withContext(Dispatchers.IO) {
            writer(recording.info).use { out ->
                recording.track.forEach(out::point)
                recording.streams.forEach { (stream, samples) ->
                    samples.forEach { out.sample(stream, it) }
                }
                recording.marks.forEach(out::mark)
            }
        }
        return add(recording.info.id)
    }

    /**
     * Files nobody took in belong to a recording that was cut off, by a crash or an empty battery.
     * [running] is the one that is still being written.
     */
    suspend fun adopt(running: String? = null) {
        val known = store.recordings().map { file(it.id).name }.toSet()
        withContext(Dispatchers.IO) { folder.listFiles { f -> f.extension == "txt" }.orEmpty() }
            .filter { it.name !in known && it.nameWithoutExtension != running }
            .forEach { if (add(it.nameWithoutExtension) == null) it.delete() }
        for (workout in store.workouts()) if (workout.method < METHOD)
            lock.withLock { calculate(workout.id) }
    }

    suspend fun merged(workout: String): Recording? {
        val parts = store.recordingsOf(workout).mapNotNull { read(it.id) }
        if (parts.isEmpty()) return null
        val merged = merge(parts)
        val row = store.workout(workout)
        return if (row?.sportEdited == true) merged.copy(info = merged.info.copy(sport = row.kind))
        else merged
    }

    suspend fun result(workout: String): WorkoutResult? =
        withContext(Dispatchers.Default) {
            val recording = merged(workout) ?: return@withContext null
            analyse(recording, profile(), yearOf(recording.info.startedAt))
        }

    /** Calculates a workout from its files again. What the user said about it stays. */
    private suspend fun calculate(id: String) {
        val recording = merged(id) ?: return
        val old = store.workout(id)
        val profile = profile()
        val year = yearOf(recording.info.startedAt)
        val row =
            withContext(Dispatchers.Default) {
                val result = analyse(recording, profile, year)
                val sport = recording.info.sport
                val max = profile.maxHeartRateOr(year)
                val resting = profile.restingHeartRate
                (old ?: WorkoutRow(id, recording.info.startedAt, sport.name)).copy(
                    startedAt = recording.info.startedAt,
                    sport = sport.name,
                    durationMs = result.durationMs,
                    movingMs = result.movingMs,
                    // Without a route the distance is the one the step counter knew.
                    metres = if (result.distance > 0) result.distance else old?.metres ?: 0.0,
                    climbed = result.climbed,
                    energy = result.energy,
                    load = result.load,
                    heartRate = result.averageHeartRate,
                    highestHeartRate = result.highestHeartRate,
                    vo2max =
                        if (max == null || resting == null) null
                        else vo2maxOf(result, sport, resting, max),
                    best1k = if (sport.onFoot) bestEffort(result.track, 1000.0) else null,
                    best5k = if (sport.onFoot) bestEffort(result.track, 5000.0) else null,
                    shape = shape(result),
                    method = METHOD,
                )
            }
        store.putWorkout(row)
    }

    suspend fun recalculate(id: String) = lock.withLock { calculate(id) }

    suspend fun recalculateAll() = store.workouts().forEach { recalculate(it.id) }

    suspend fun rename(id: String, title: String?, sport: Sport) {
        val row = store.workout(id) ?: return
        store.putWorkout(
            row.copy(
                title = title?.trim()?.ifEmpty { null },
                sport = sport.name,
                sportEdited = row.sportEdited || row.sport != sport.name,
            )
        )
        if (row.sport != sport.name) recalculate(id)
    }

    /** Hides a workout. Its raw files stay, so it can come back. */
    suspend fun setDeleted(id: String, deleted: Boolean) {
        store.workout(id)?.let { store.putWorkout(it.copy(deleted = deleted)) }
    }

    suspend fun restoreDeleted(): Int = store.restoreWorkouts()

    /** Removes a recording that was thrown away right after it ended. */
    suspend fun discard(id: String) = withContext(Dispatchers.IO) { file(id).delete() }

    private fun shape(result: WorkoutResult): String {
        val track = result.track
        if (track.size < 10) return ""
        val shrink = kotlin.math.cos(Math.toRadians(track.first().latitude))
        val xs = track.map { it.longitude * shrink }
        val ys = track.map { -it.latitude }
        val size = max(xs.max() - xs.min(), ys.max() - ys.min()).coerceAtLeast(1e-9)
        val left = (size - (xs.max() - xs.min())) / 2 - xs.min()
        val top = (size - (ys.max() - ys.min())) / 2 - ys.min()
        val step = max(1, track.size / 60)
        return track.indices
            .filter { it % step == 0 || it == track.lastIndex }
            .joinToString(" ") { i ->
                "${((xs[i] + left) / size * 100).toInt()},${((ys[i] + top) / size * 100).toInt()}"
            }
    }

    private fun yearOf(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).year

    /** The profile with the resting heart rate we measured, unless the user gave one. */
    suspend fun profile(): Profile {
        val given = settings.data.value.profile
        val weight = given.weightKg ?: store.lastBody(BodyKind.WEIGHT.name)?.value
        val resting =
            given.restingHeartRate
                ?: store.lastBody(BodyKind.RESTING_HEART_RATE.name)?.value?.toInt()
        return given.copy(weightKg = weight, restingHeartRate = resting)
    }

    // Days

    fun watchDay(date: LocalDate): Flow<DayResult> {
        val from = date.firstMinute()
        return store
            .watchMinutes(from, from + 24 * 60)
            .combine(settings.data) { rows, _ -> rows }
            .combine(minuteTicks()) { rows, now ->
                day(rows.map { it.toMinute() }, from, now, profile(), date.year)
            }
            .flowOn(Dispatchers.Default)
    }

    suspend fun day(date: LocalDate): DayResult {
        val from = date.firstMinute()
        val rows = store.minutes(from, from + 24 * 60).map { it.toMinute() }
        return withContext(Dispatchers.Default) {
            day(rows, from, nowMinute(), profile(), date.year)
        }
    }

    /** Adds to what is already known about a minute, for sources that deliver in pieces. */
    suspend fun addToMinutes(minutes: List<Minute>) = lock.withLock {
        val rows =
            minutes
                .groupBy { it.minute to it.source }
                .map { (key, parts) ->
                    val old = store.minute(key.first, key.second.key.toString())
                    MinuteRow(
                        key.first,
                        key.second.key.toString(),
                        (old?.steps ?: 0) + parts.sumOf { it.steps },
                        (old?.floors ?: 0.0) + parts.sumOf { it.floors },
                        (old?.metres ?: 0.0) + parts.sumOf { it.metres },
                        (old?.energy ?: 0.0) + parts.sumOf { it.energy },
                        parts.lastOrNull { it.heartRate != null }?.heartRate ?: old?.heartRate,
                    )
                }
        store.putMinutes(rows)
    }

    /** Nights, resting heart rate and unnoticed walks of the last days. */
    suspend fun review(days: Long = 2) {
        val today = LocalDate.now()
        for (back in days downTo 0) {
            val date = today.minusDays(back)
            val start = date.firstMinute()
            val rows = store.minutes(start - 12 * 60, start + 24 * 60).map { it.toMinute() }

            // The night that ends on this day, between noon and noon.
            val known = store.night(date.toEpochDay())
            val sleep =
                joinSleep(
                        store
                            .asleep(start - 12 * 60)
                            .map { it.start..it.stop }
                            .filter { it.last > start - 6 * 60 && it.last <= start + 14 * 60 }
                    )
                    .maxByOrNull { it.last - it.first }
            if (sleep != null && (known == null || known.source == "w"))
                store.putNight(night(sleep.first, sleep.last, rows).toRow(date.toEpochDay(), "w"))

            val resting = restingHeartRate(rows)
            if (resting != null)
                store.putBody(
                    listOf(
                        BodyRow(
                            BodyKind.RESTING_HEART_RATE.name,
                            start * 60_000,
                            resting.toDouble(),
                            "watch",
                        )
                    )
                )

            val workouts =
                store.recordingsBetween((start - 24 * 60) * 60_000, (start + 24 * 60) * 60_000)
            for (found in detect(rows.filter { it.minute >= start })) {
                // Not while it still goes on, and not what was recorded anyway.
                if (found.to > nowMinute() - 5) continue
                val from = found.from * 60_000
                val to = found.to * 60_000
                if (workouts.any { it.startedAt < to && it.startedAt + it.durationMs > from })
                    continue
                if (store.detectedBetween(found.from, found.to).isNotEmpty()) continue
                store.addDetected(
                    DetectedRow(found.from, found.to, found.sport.name, found.steps, found.metres)
                )
            }
        }
    }

    /** Turns a walk nobody recorded into a workout, from the minutes. It has no route. */
    suspend fun keep(detected: DetectedRow): String? {
        val minutes = store.minutes(detected.start, detected.stop).map { it.toMinute() }
        val id = "detected-${detected.start}"
        withContext(Dispatchers.IO) {
            writer(
                    RecordingInfo(
                        id,
                        Source.WATCH,
                        Sport.valueOf(detected.sport),
                        detected.start * 60_000,
                        ZoneId.systemDefault().id,
                    )
                )
                .use { out ->
                    var steps = 0
                    for ((time, group) in
                        minutes.groupBy { (it.minute - detected.start) * 60_000 }.toSortedMap()) {
                        group
                            .minBy { it.source.ordinal }
                            .heartRate
                            ?.let { rate ->
                                out.sample(
                                    Stream.HEART_RATE,
                                    Sample(
                                        time,
                                        rate.toDouble(),
                                        Source.WATCH,
                                    ),
                                )
                            }
                        steps += group.maxOf { it.steps }
                        out.sample(
                            Stream.STEPS,
                            Sample(
                                time + 60_000,
                                steps.toDouble(),
                                Source.WATCH,
                            ),
                        )
                    }
                    out.mark(
                        Mark(
                            (detected.stop - detected.start) * 60_000,
                            MarkType.END,
                        )
                    )
                }
        }
        store.answer(detected.start, 1)
        val workout = add(id) ?: return null
        store.workout(workout)?.let {
            if (it.metres == 0.0) store.putWorkout(it.copy(metres = detected.metres))
        }
        return workout
    }

    companion object {
        const val FOLDER = "recordings"
        // It only holds the context of the application, which lives as long.
        @SuppressLint("StaticFieldLeak") @Volatile private var instance: Library? = null

        fun of(context: Context): Library =
            instance ?: synchronized(this) { instance ?: Library(context).also { instance = it } }
    }
}
