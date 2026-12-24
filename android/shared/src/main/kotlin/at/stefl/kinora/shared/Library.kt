package at.stefl.kinora.shared

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings.Global
import androidx.core.content.edit
import androidx.room.withTransaction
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
import at.stefl.kinora.core.awakeWithin
import at.stefl.kinora.core.bestEffort
import at.stefl.kinora.core.day
import at.stefl.kinora.core.detect
import at.stefl.kinora.core.joinSleep
import at.stefl.kinora.core.merge
import at.stefl.kinora.core.night
import at.stefl.kinora.core.readRecording
import at.stefl.kinora.core.restingHeartRate
import at.stefl.kinora.core.sameWorkout
import at.stefl.kinora.core.stretches
import at.stefl.kinora.core.vo2maxOf
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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

/** A recording that was cut off, and where its clock began. */
data class Interrupted(val id: String, val started: Long)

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

    /** The recordings being written by this process. Nobody else may touch their files. */
    private val active = ConcurrentHashMap.newKeySet<String>()
    private val memory = context.getSharedPreferences("running", Context.MODE_PRIVATE)
    private val boot
        get() = Global.getInt(context.contentResolver, Global.BOOT_COUNT, 0)

    /** Remembers what is running on the disk, at once, in case the app is cut off. */
    fun began(id: String, started: Long) =
        memory.edit(commit = true) {
            putString("id", id)
            putLong("started", started)
            putInt("boot", boot)
            putInt("times", 0)
        }

    fun repeated() = memory.edit(commit = true) { putInt("times", memory.getInt("times", 0) + 1) }

    fun ended(id: String) {
        active -= id
        if (memory.getString("id", null) == id) memory.edit(commit = true) { clear() }
    }

    /** A recording that was cut off a moment ago and can go on, if there is one. */
    fun interrupted(): Interrupted? {
        val id = memory.getString("id", null) ?: return null
        val file = file(id)
        // If going on fails again and again, it is better to keep what there is.
        if (id in active || !file.exists() || memory.getInt("times", 0) >= 3) return null
        if (memory.getInt("boot", -1) != boot) return null
        if (System.currentTimeMillis() - file.lastModified() !in 0..RESUME_WITHIN_MS) return null
        return Interrupted(id, memory.getLong("started", 0))
    }

    /** Opens the file of a recording to go on with it, after its last whole line. */
    fun reopen(info: RecordingInfo): RecordingWriter {
        active += info.id
        val file = file(info.id)
        RandomAccessFile(file, "rw").use { raw ->
            var end = raw.length()
            while (end > 0) {
                raw.seek(end - 1)
                if (raw.read() == '\n'.code) break
                end--
            }
            raw.setLength(end)
        }
        return RecordingWriter(FileWriter(file, true).buffered(), info, append = true)
    }

    fun newRecording(sport: Sport, source: Source): RecordingInfo =
        RecordingInfo(
                UUID.randomUUID().toString(),
                source,
                sport,
                System.currentTimeMillis(),
                ZoneId.systemDefault().id,
            )
            .also { active += it.id }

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
    suspend fun add(id: String): String? = lock.withLock { takeIn(id) }

    private suspend fun takeIn(id: String): String? {
        store.recording(id)?.let {
            if (store.workout(it.workout) == null) calculate(it.workout)
            return it.workout
        }
        val recording = read(id) ?: return null
        val info = recording.info
        val duration = recording.durationMs
        val day = 24 * 3_600_000L
        // A workout the user deleted takes in nothing: the new recording would be gone with it.
        val same =
            store
                .recordingsBetween(info.startedAt - day, info.startedAt + day)
                .filter { sameWorkout(info, duration, it.info(), it.durationMs) }
                .map { it.workout }
                .distinct()
                .filter { store.workout(it)?.deleted != true }
        val workout = same.firstOrNull() ?: id
        // All or nothing: a recording without its workout would never be seen.
        database.withTransaction {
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
            // One device had two parts, and this recording shows that they belong together.
            same.drop(1).forEach { unite(workout, it) }
            calculate(workout)
            store.withdrawDetected(
                info.startedAt / 60_000,
                (info.startedAt + duration) / 60_000,
            )
        }
        return workout
    }

    /** Moves the recordings of [other] to [workout], with what the user said about them. */
    private suspend fun unite(workout: String, other: String) {
        val said = store.workout(other)
        val kept = store.workout(workout)
        if (said != null && kept != null) {
            val sport = if (!kept.sportEdited && said.sportEdited) said else kept
            store.putWorkout(
                kept.copy(
                    title = kept.title ?: said.title,
                    gear = kept.gear ?: said.gear,
                    sport = sport.sport,
                    sportEdited = sport.sportEdited,
                )
            )
        }
        store.moveRecordings(other, workout)
        store.removeWorkout(other)
    }

    /** Puts a whole file in its place at once, so that a crash leaves no half one. */
    private suspend fun place(id: String, write: (File) -> Unit) =
        withContext(Dispatchers.IO) {
            val temporary = File(folder, "${file(id).name}.part")
            write(temporary)
            if (!temporary.renameTo(file(id))) throw IOException("rename $id")
        }

    private suspend fun place(recording: Recording) =
        place(recording.info.id) { file ->
            RecordingWriter(file.bufferedWriter(), recording.info).use { out ->
                recording.track.forEach(out::point)
                recording.streams.forEach { (stream, samples) ->
                    samples.forEach { out.sample(stream, it) }
                }
                recording.marks.forEach(out::mark)
            }
        }

    /** Stores a file received and takes it in. What is there already is never written again. */
    suspend fun receive(id: String, input: InputStream): String? = lock.withLock {
        if (store.recording(id) == null)
            place(id) { file -> file.outputStream().use { input.copyTo(it) } }
        takeIn(id)
    }

    suspend fun import(recording: Recording): String? = lock.withLock {
        if (store.recording(recording.info.id) == null) place(recording)
        takeIn(recording.info.id)
    }

    /**
     * What the user says is written whole, even when they leave the screen meanwhile, and never at
     * the same time as a calculation, which would write the old row back.
     */
    private suspend fun <T> said(write: suspend () -> T): T =
        withContext(NonCancellable) { lock.withLock { write() } }

    /**
     * Files nobody took in belong to a recording that was cut off, by a crash or an empty battery.
     * One that can still go on is left alone.
     */
    suspend fun adopt() {
        val known = store.recordings().map { file(it.id).name }.toSet()
        val files =
            withContext(Dispatchers.IO) { folder.listFiles { f -> f.extension == "txt" }.orEmpty() }
        val waiting = interrupted()?.id
        for (file in files) {
            val id = file.nameWithoutExtension
            if (file.name in known || id in active || id == waiting) continue
            // Not even the first line was written: nothing is lost with it.
            if (add(id) == null && file.length() < 100) file.delete()
        }
        for (row in store.recordings()) if (store.workout(row.workout) == null)
            lock.withLock { calculate(row.workout) }
        for (workout in store.workouts()) if (workout.method < METHOD)
            lock.withLock { calculate(workout.id) }
    }

    suspend fun merged(workout: String): Recording? {
        val all = store.recordingsOf(workout).mapNotNull { read(it.id) }
        // What was recorded knows better than what was only noticed at the same time.
        val recorded = all.filter { !it.info.noticed }
        val parts = all.filter { part -> !part.info.noticed || recorded.none { it.overlaps(part) } }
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

    private fun Recording.overlaps(other: Recording) =
        info.startedAt < other.info.startedAt + other.durationMs &&
            other.info.startedAt < info.startedAt + durationMs

    /** The distance of the parts that were only noticed, and have no route to measure. */
    private suspend fun noticedMetres(workout: String): Double {
        val rows = store.recordingsOf(workout)
        val recorded = rows.filter { !it.info().noticed }
        return rows
            .filter { part ->
                part.info().noticed &&
                    recorded.none {
                        it.startedAt < part.startedAt + part.durationMs &&
                            part.startedAt < it.startedAt + it.durationMs
                    }
            }
            .sumOf { store.detectedMetres(it.startedAt / 60_000) ?: 0.0 }
    }

    /** Calculates a workout from its files again. What the user said about it stays. */
    private suspend fun calculate(id: String) {
        val recording = merged(id) ?: return
        val old = store.workout(id)
        val usual =
            if (old == null) gearFor(recording.info.sport, recording.info.startedAt) else null
        val noticed = noticedMetres(id)
        val profile = profile()
        val year = yearOf(recording.info.startedAt)
        val row =
            withContext(Dispatchers.Default) {
                val result = analyse(recording, profile, year)
                val sport = recording.info.sport
                val max = profile.maxHeartRateOr(year)
                val resting = profile.restingHeartRate
                (old ?: WorkoutRow(id, recording.info.startedAt, sport.name, gear = usual)).copy(
                    startedAt = recording.info.startedAt,
                    sport = sport.name,
                    durationMs = result.durationMs,
                    movingMs = result.movingMs,
                    // Without a route the distance is the one the step counter knew.
                    metres =
                        if (result.distance > 0) result.distance + noticed
                        else old?.metres ?: noticed,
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

    /** If it is cut off, [adopt] does the rest at the next start. */
    suspend fun recalculateAll() {
        store.outdateWorkouts()
        store.workouts().forEach { recalculate(it.id) }
    }

    /** @param metres only counts where no distance was measured. */
    suspend fun rename(id: String, title: String?, sport: Sport, metres: Double? = null) = said {
        val row = store.workout(id) ?: return@said
        store.putWorkout(
            row.copy(
                title = title?.trim()?.ifEmpty { null },
                metres = metres ?: row.metres,
                sport = sport.name,
                sportEdited = row.sportEdited || row.sport != sport.name,
                gear = if (stillFits(row.gear, sport)) row.gear else gearFor(sport, row.startedAt),
            )
        )
        if (row.sport != sport.name) calculate(id)
    }

    // Joining

    /** Workouts of the same kind within half a day that [row] can be joined with. */
    suspend fun neighbours(row: WorkoutRow): List<WorkoutRow> =
        store
            .workouts()
            .filter {
                it.id != row.id &&
                    (it.kind == row.kind || it.kind.onFoot && row.kind.onFoot) &&
                    gap(it, row) <= 12 * 3_600_000L
            }
            .sortedBy { gap(it, row) }

    private fun gap(a: WorkoutRow, b: WorkoutRow) =
        max(b.startedAt - a.startedAt - a.durationMs, a.startedAt - b.startedAt - b.durationMs)

    /** Makes one workout of two. [id] stays, [other] goes into it. */
    suspend fun join(id: String, other: String) = said {
        database.withTransaction { joinNow(id, other) }
    }

    private suspend fun joinNow(id: String, other: String) {
        val both = listOfNotNull(store.workout(id), store.workout(other))
        if (both.size < 2) return
        for (row in both) if (row.shape.isEmpty())
            // The user may have typed the distance in, and it belongs to this part.
            store
                .recordingsOf(row.id)
                .singleOrNull()
                ?.takeIf { it.info().noticed }
                ?.let { store.setDetectedMetres(it.startedAt / 60_000, row.metres) }
        unite(id, other)
        store.workout(id)?.let { store.putWorkout(it.copy(metres = both.sumOf { w -> w.metres })) }
        calculate(id)
    }

    /** The recordings of a workout that lie one after the other, each with those beside it. */
    suspend fun stretchesOf(id: String): List<List<RecordingRow>> =
        stretches(store.recordingsOf(id)) { it.startedAt..it.startedAt + it.durationMs }

    /** The opposite of [join]: every stretch is a workout of its own again. */
    suspend fun takeApart(id: String) = said {
        val row = store.workout(id) ?: return@said
        val all = stretchesOf(id)
        if (all.size < 2) return@said
        database.withTransaction {
            for (stretch in all.drop(1)) {
                val first = stretch.first().id
                val new = if (store.workout(first) == null) first else UUID.randomUUID().toString()
                stretch.forEach { store.moveRecording(it.id, new) }
                calculate(new)
                if (store.workout(new)?.sport == row.sport) store.setGear(new, row.gear)
            }
            store.putWorkout(row.copy(metres = noticedMetres(id)))
            calculate(id)
        }
    }

    // Shoes and bikes

    /** Nobody runs in a bike. What the user chose stays if it can. */
    private suspend fun stillFits(gear: String?, sport: Sport): Boolean =
        when (gear) {
            null -> false
            "" -> true
            else ->
                store.gear().firstOrNull { it.id == gear }?.let { sport in it.type.sports } == true
        }

    /** Null for none. */
    suspend fun chooseGear(workout: String, gear: String?) = said {
        store.setGear(workout, gear.orEmpty())
    }

    private suspend fun gearFor(sport: Sport, startedAt: Long): String? {
        val day = dayOf(startedAt)
        return store
            .gear()
            .firstOrNull { !it.retired && it.since <= day && sport in it.defaults }
            ?.id
    }

    private fun dayOf(time: Long) =
        Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    /**
     * Keeps shoes or a bike. When it is new, or its first day or its sports change, the workouts
     * since that day that have none yet get it.
     */
    suspend fun saveGear(row: GearRow) = said {
        database.withTransaction {
            val old = store.gear().firstOrNull { it.id == row.id }
            val reaches = old?.since != row.since || old.defaults != row.defaults
            // One sport, one default.
            if (!row.retired)
                for (other in store.gear()) if (other.id != row.id && !other.retired) {
                    val left = other.defaults - row.defaults
                    if (left != other.defaults)
                        store.putGear(other.copy(sports = left.joinToString(" ") { it.name }))
                }
            store.putGear(row)
            if (!row.retired && reaches)
                for (workout in store.workouts()) if (
                    workout.gear == null &&
                        workout.kind in row.defaults &&
                        dayOf(workout.startedAt) >= row.since
                )
                    store.setGear(workout.id, row.id)
        }
    }

    /** Forgets it. Its workouts stay, without it. */
    suspend fun removeGear(id: String) = said {
        database.withTransaction {
            store.clearGear(id)
            store.removeGear(id)
        }
    }

    /** Hides a workout. Its raw files stay, so it can come back. */
    suspend fun delete(id: String) = said { store.deleteWorkout(id) }

    /** Brings back what was deleted, and returns how many. */
    suspend fun restoreDeleted(): Int = said {
        val back = store.deletedWorkouts()
        store.restoreWorkouts()
        // The other device may have brought the same workout meanwhile.
        val day = 24 * 3_600_000L
        for (workout in back) for (row in store.recordingsOf(workout)) {
            val same =
                store
                    .recordingsBetween(row.startedAt - day, row.startedAt + day)
                    .filter {
                        it.workout != workout &&
                            sameWorkout(row.info(), row.durationMs, it.info(), it.durationMs)
                    }
                    .map { it.workout }
                    .distinct()
            if (same.isEmpty()) continue
            database.withTransaction {
                same.forEach { unite(workout, it) }
                calculate(workout)
            }
        }
        back.size
    }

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
        val to = date.plusDays(1).firstMinute()
        return store
            .watchMinutes(from, to)
            .combine(settings.data) { rows, _ -> rows }
            .combine(minuteTicks()) { rows, now ->
                calculated(rows, date, now)
            }
            .flowOn(Dispatchers.Default)
    }

    suspend fun day(date: LocalDate): DayResult {
        val rows = store.minutes(date.firstMinute(), date.plusDays(1).firstMinute())
        return withContext(Dispatchers.Default) { calculated(rows, date, nowMinute()) }
    }

    private suspend fun calculated(rows: List<MinuteRow>, date: LocalDate, now: Long): DayResult {
        val zone = ZoneId.systemDefault()
        return day(
            rows.map { it.toMinute() },
            date.firstMinute(),
            now,
            profile(),
            date.year,
            date.plusDays(1).firstMinute(),
        ) { minute ->
            val time = Instant.ofEpochSecond(minute * 60).atZone(zone)
            time.hour * 60 + time.minute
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
            val end = date.plusDays(1).firstMinute()
            val rows = store.minutes(start - 12 * 60, end).map { it.toMinute() }

            // The night that ends on this day, between noon and noon.
            val known = store.night(date.toEpochDay())
            val asleep =
                store
                    .asleep(start - 12 * 60)
                    .map { it.start..it.stop }
                    .filter { it.last > start - 6 * 60 && it.last <= start + 14 * 60 }
                    // Nobody sleeps that long: the watch was lying around.
                    .filter { it.last - it.first <= 16 * 60 }
            val sleep = joinSleep(asleep).maxByOrNull { it.last - it.first }
            if (sleep != null && (known == null || known.source == "w"))
                store.putNight(
                    night(sleep.first, sleep.last, rows, awakeWithin(sleep, asleep))
                        .toRow(date.toEpochDay(), "w")
                )

            val resting = restingHeartRate(rows.filter { it.minute >= start })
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

            val workouts = store.recordingsBetween((start - 24 * 60) * 60_000, end * 60_000)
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

    /** A ride somebody noticed. A stop of up to ten minutes doesn't end it. */
    suspend fun noticeRide(from: Long, to: Long) = lock.withLock {
        val before = store.openRide(from - 10)?.takeIf { it.start <= from }
        // Rough ground looks like steps.
        store.withdrawDetected(from, to, Sport.RIDE.name)
        if (before != null) store.extendDetected(before.start, maxOf(before.stop, to))
        else store.addDetected(DetectedRow(from, to, Sport.RIDE.name, 0, 0.0))
    }

    /**
     * Makes workouts of the walks and runs that were noticed, unless the user wants to be asked. It
     * waits half an hour for a recording, or for the heart rate from the watch.
     */
    suspend fun addNoticed() {
        if (!settings.data.value.addNoticed) return
        for (row in store.openDetected(nowMinute() - 2 * 24 * 60, nowMinute() - 30)) {
            val workout = keep(row)?.let { store.workout(it) } ?: continue
            // Somebody forgot to start again after a stop, or stopped too early.
            val near =
                neighbours(workout).firstOrNull {
                    it.kind == workout.kind && gap(it, workout) <= 10 * 60_000L
                } ?: continue
            join(near.id, workout.id)
        }
    }

    /**
     * Turns a walk nobody recorded into a workout, from the minutes. It has no route. When a
     * recording of it arrived in the meantime, that one is the workout.
     */
    suspend fun keep(detected: DetectedRow): String? {
        val start = detected.start * 60_000
        val stop = detected.stop * 60_000
        val recorded =
            store.recordingsBetween(start - 24 * 3_600_000L, stop).firstOrNull {
                it.startedAt + it.durationMs > start && store.workout(it.workout)?.deleted == false
            }
        if (recorded != null) {
            store.answer(detected.start, WITHDRAWN)
            return recorded.workout
        }
        val minutes = store.minutes(detected.start, detected.stop).map { it.toMinute() }
        val heart = mutableListOf<Sample>()
        val steps = mutableListOf<Sample>()
        var sum = 0
        for ((time, group) in
            minutes.groupBy { (it.minute - detected.start) * 60_000 }.toSortedMap()) {
            group
                .filter { it.heartRate != null }
                .minByOrNull { it.source.ordinal }
                ?.heartRate
                ?.let {
                    heart += Sample(time, it.toDouble(), Source.WATCH)
                }
            if (detected.sport == Sport.RIDE.name) continue
            sum += group.maxOf { it.steps }
            steps += Sample(time + 60_000, sum.toDouble(), Source.WATCH)
        }
        val info =
            RecordingInfo(
                RecordingInfo.NOTICED + detected.start,
                Source.WATCH,
                Sport.valueOf(detected.sport),
                start,
                ZoneId.systemDefault().id,
            )
        val workout =
            import(
                Recording(
                    info,
                    emptyList(),
                    mapOf(Stream.HEART_RATE to heart, Stream.STEPS to steps),
                    listOf(Mark(stop - start, MarkType.END)),
                )
            ) ?: return null
        store.answer(detected.start, 1)
        store.setMetresIfNone(workout, detected.metres)
        return workout
    }

    companion object {
        const val FOLDER = "recordings"
        private const val WITHDRAWN = 3
        /** Longer than that, and nobody is still running. */
        private const val RESUME_WITHIN_MS = 30 * 60_000L
        // It only holds the context of the application, which lives as long.
        @SuppressLint("StaticFieldLeak") @Volatile private var instance: Library? = null

        fun of(context: Context): Library =
            instance ?: synchronized(this) { instance ?: Library(context).also { instance = it } }
    }
}
