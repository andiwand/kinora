package at.stefl.kinora.shared

import android.annotation.SuppressLint
import android.content.Context
import android.database.sqlite.SQLiteException
import android.provider.Settings.Global
import android.util.Log
import androidx.core.content.edit
import androidx.room.withTransaction
import at.stefl.kinora.core.Away
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Expected
import at.stefl.kinora.core.Mark
import at.stefl.kinora.core.MarkType
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.NightSign
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Readiness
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
import at.stefl.kinora.core.away
import at.stefl.kinora.core.bestEffort
import at.stefl.kinora.core.day
import at.stefl.kinora.core.detect
import at.stefl.kinora.core.expectedEnergy
import at.stefl.kinora.core.hasWholeRoute
import at.stefl.kinora.core.joinSleep
import at.stefl.kinora.core.median
import at.stefl.kinora.core.merge
import at.stefl.kinora.core.mostlyAtOnce
import at.stefl.kinora.core.night
import at.stefl.kinora.core.raisedMinutes
import at.stefl.kinora.core.readPlan
import at.stefl.kinora.core.readRecording
import at.stefl.kinora.core.readiness
import at.stefl.kinora.core.restingHeartRate
import at.stefl.kinora.core.sameWorkout
import at.stefl.kinora.core.stillHeart
import at.stefl.kinora.core.stretches
import at.stefl.kinora.core.usualStill
import at.stefl.kinora.core.vo2maxOf
import at.stefl.kinora.core.wholeMinutes
import at.stefl.kinora.core.withoutLongTwins
import at.stefl.kinora.core.writeWorkout
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Raise it when a calculation changes: every workout is then calculated again. */
private const val METHOD = 6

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

    /** Keeps a plan. An active one becomes the one that is followed, here and on the watch. */
    suspend fun putPlan(row: PlanRow) {
        store.putPlan(row)
        if (row.active) store.followPlan(row.id)
        planChanged()
    }

    suspend fun removePlan(id: String) {
        store.removePlan(id)
        planChanged()
    }

    /** The settings carry the days of the plan to the watch. */
    suspend fun planChanged() {
        val row = store.plans().firstOrNull { it.active }
        val plan = row?.let { readPlan(it.text).plan }
        val agenda =
            plan
                ?.weeks
                ?.flatMapIndexed { week, w ->
                    w.days.map {
                        val day = row.start + week * 7 + it.day.value - 1
                        "$day ${writeWorkout(it.workout)}"
                    }
                }
                .orEmpty()
        if (agenda != settings.data.value.agenda) settings.change { it.copy(agenda = agenda) }
    }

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

    /** Nobody else takes the recording in from here on. */
    fun claim(id: String) {
        active += id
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

    /**
     * For calculating: an imported route of a few scattered points is none. The file keeps them.
     */
    private suspend fun trusted(row: RecordingRow): Recording? {
        val recording = read(row.id) ?: return null
        val fine = recording.info.source != Source.IMPORT || hasWholeRoute(recording, row.metres)
        return if (fine) recording else recording.copy(track = emptyList())
    }

    fun open(id: String): InputStream = file(id).inputStream()

    /**
     * Takes in a file that ended, came from the other device or was imported. Doing it twice
     * changes nothing.
     */
    suspend fun add(id: String): String? = lock.withLock { takeIn(id) }

    private suspend fun takeIn(id: String, metres: Double? = null): String? {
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
                    metres = metres,
                )
            )
            // One device had two parts, and this recording shows that they belong together.
            same.drop(1).forEach { unite(workout, it) }
            calculate(workout)
            withdraw(info.startedAt, duration)
        }
        return workout
    }

    /** What was noticed isn't news any more when most of it was recorded. */
    private suspend fun withdraw(startedAt: Long, durationMs: Long, except: Sport? = null) {
        val from = startedAt / 60_000
        for (row in store.detectedBetween(from, from + durationMs / 60_000 + 1)) if (
            row.answer == OPEN &&
                row.sport != except?.name &&
                mostlyAtOnce(startedAt, durationMs, row.startedAt, row.durationMs)
        )
            store.answer(row.start, WITHDRAWN)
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
                recording.planned?.let(out::planned)
                recording.marks.forEach(out::mark)
            }
        }

    /** Stores a file received and takes it in. What is there already is never written again. */
    suspend fun receive(id: String, input: InputStream): String? = lock.withLock {
        if (store.recording(id) == null)
            place(id) { file -> file.outputStream().use { input.copyTo(it) } }
        takeIn(id)
    }

    /** @param metres the distance the file states. It counts where there is no whole route. */
    suspend fun import(recording: Recording, metres: Double? = null): String? = lock.withLock {
        val info = recording.info
        // The ID is made of the start. Two that differ can begin in the same second.
        val other =
            store.recording(info.id)?.let {
                it.durationMs != recording.durationMs || it.sport != info.sport.name
            } == true
        val id = if (other) "${info.id}-${recording.durationMs}" else info.id
        if (store.recording(id) == null) place(recording.copy(info = info.copy(id = id)))
        takeIn(id, metres)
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
            if (unlessFull { add(id) } == null && file.length() < 100) file.delete()
        }
        unlessFull {
            for (row in store.recordings()) if (store.workout(row.workout) == null)
                lock.withLock { calculate(row.workout) }
            for (workout in store.workouts()) if (workout.method < METHOD)
                lock.withLock { calculate(workout.id) }
        }
    }

    /**
     * On a full storage the database takes nothing more. The file of a recording is there all the
     * same, and the next start takes it in.
     */
    private suspend fun <T> unlessFull(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: SQLiteException) {
            Log.w("Kinora", "taking in: ${e.javaClass.simpleName}")
            null
        }

    /** Takes in a recording that just ended, now or when there is room again. */
    suspend fun addEnded(id: String): String? = unlessFull { add(id) }

    suspend fun merged(workout: String): Recording? {
        val all =
            withoutLongTwins(
                store.recordingsOf(workout).mapNotNull { row ->
                    trusted(row)?.let { it to row.metres }
                }
            )
        // What was recorded knows better than what was only noticed at the same time.
        val recorded = all.filter { !it.info.noticed }
        val parts = all.filter { part -> !part.info.noticed || recorded.none { it.overlaps(part) } }
        if (parts.isEmpty()) return null
        val merged = merge(parts.map(::wholeMinutes))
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

    /** Recordings of the same time without a route, and the distance that is known all the same. */
    data class Routeless(val parts: List<RecordingRow>, val activeMs: Long) {
        // What was recorded knows better than what was only noticed at the same time.
        val metres: Double?
            get() = parts.sortedBy { it.info().noticed }.firstNotNullOfOrNull { it.metres }
    }

    suspend fun routeless(workout: String): List<Routeless> =
        stretchesOf(workout).mapNotNull { stretch ->
            val parts = stretch.mapNotNull { trusted(it) }
            if (parts.isEmpty() || parts.any { it.track.size > 1 }) return@mapNotNull null
            val whole = merge(parts)
            Routeless(stretch, whole.durationMs - whole.pauses().sumOf { it.last - it.first })
        }

    /** Calculates a workout from its files again. What the user said about it stays. */
    private suspend fun calculate(id: String) {
        val recording = merged(id) ?: return
        val old = store.workout(id)
        val usual =
            if (old == null) gearFor(recording.info.sport, recording.info.startedAt) else null
        val beside = routeless(id)
        val typed = beside.sumOf { it.metres ?: 0.0 }
        val unknownMs = beside.filter { it.metres == null }.sumOf { it.activeMs }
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
                    metres = result.distance + typed,
                    measuredMs = (result.movingMs - unknownMs).coerceAtLeast(0),
                    climbed = result.climbed,
                    energy = result.energy,
                    load = result.load,
                    heartRate = result.averageHeartRate,
                    highestHeartRate = result.highestHeartRate,
                    vo2max =
                        if (max == null || resting == null) null
                        else vo2maxOf(result, sport, resting, max),
                    cadence = result.cadence,
                    stepLength = result.stepLength,
                    contact = result.contact,
                    bounce = result.bounce,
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

    /** @param metres the whole distance. Only the parts without a route take it. */
    suspend fun rename(id: String, title: String?, sport: Sport, metres: Double? = null) = said {
        val row = store.workout(id) ?: return@said
        store.putWorkout(
            row.copy(
                title = title?.trim()?.ifEmpty { null },
                sport = sport.name,
                sportEdited = row.sportEdited || row.sport != sport.name,
                gear = if (stillFits(row.gear, sport)) row.gear else gearFor(sport, row.startedAt),
            )
        )
        if (metres != null) share(id, metres)
        if (metres != null || row.sport != sport.name) calculate(id)
    }

    /** Shares what the routes didn't measure among the parts without one. */
    private suspend fun share(id: String, metres: Double) {
        val parts = routeless(id)
        val measured = (store.workout(id)?.metres ?: 0.0) - parts.sumOf { it.metres ?: 0.0 }
        val rest = (metres - measured).coerceAtLeast(0.0)
        val weights =
            if (parts.all { (it.metres ?: 0.0) > 0 }) parts.map { it.metres!! }
            else parts.map { it.activeMs.toDouble() }
        val all = weights.sum()
        for ((part, weight) in parts.zip(weights)) {
            val own = if (rest > 0 && all > 0) rest * weight / all else null
            part.parts.forEachIndexed { i, row ->
                store.setRecordedMetres(row.id, own.takeIf { i == 0 })
            }
        }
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
        if (id == other) return
        for (row in listOf(id, other).map { store.workout(it) ?: return }) {
            // One that was joined already remembers the others.
            val first = store.recordingsOf(row.id).firstOrNull() ?: continue
            store.setSaid(first.id, row.title, row.sport.takeIf { row.sportEdited }, row.gear)
        }
        unite(id, other)
        calculate(id)
    }

    /** The recordings of a workout that lie one after the other, each with those beside it. */
    suspend fun stretchesOf(id: String): List<List<RecordingRow>> =
        stretches(store.recordingsOf(id)) { it.startedAt..it.startedAt + it.durationMs }

    /**
     * The recording that remembers what was said before joining. It is not always the first: the
     * other device may have brought an earlier one since.
     */
    private fun List<RecordingRow>.withWords() =
        firstOrNull { it.saidTitle != null || it.saidSport != null || it.saidGear != null }
            ?: first()

    /** The opposite of [join]: every stretch is a workout of its own again. */
    suspend fun takeApart(id: String) = said {
        val row = store.workout(id) ?: return@said
        val all = stretchesOf(id)
        if (all.size < 2) return@said
        database.withTransaction {
            for (stretch in all.drop(1)) {
                val said = stretch.withWords()
                val first = stretch.first().id
                val new = if (store.workout(first) == null) first else UUID.randomUUID().toString()
                stretch.forEach { store.moveRecording(it.id, new) }
                store.putWorkout(
                    WorkoutRow(
                        new,
                        said.startedAt,
                        said.saidSport ?: said.sport,
                        title = said.saidTitle,
                        sportEdited = said.saidSport != null,
                        gear = said.saidGear,
                    )
                )
                calculate(new)
            }
            // What was said since then stays here, but not what came from the others.
            val said = all.first().withWords()
            val others = all.drop(1).map { it.withWords() }
            val chosen = row.sportEdited && others.none { it.saidSport == row.sport }
            store.putWorkout(
                row.copy(
                    title =
                        if (others.any { it.saidTitle == row.title }) said.saidTitle else row.title,
                    sport = if (chosen) row.sport else said.saidSport ?: said.sport,
                    sportEdited = chosen || said.saidSport != null,
                    gear = if (others.any { it.saidGear == row.gear }) said.saidGear else row.gear,
                )
            )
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

    /**
     * The maximum heart rate follows the workouts of the last two years. Zones and load depend on
     * it, so a new one means calculating again.
     */
    suspend fun learnMaximum() {
        val from = System.currentTimeMillis() - 730 * 24 * 3_600_000L
        val highest = store.highestHeartRate(from)
        val old = settings.data.value.profile
        if (highest == old.measuredMaxHeartRate) return
        settings.change { d ->
            d.copy(profile = d.profile.copy(measuredMaxHeartRate = highest))
        }
        val year = LocalDate.now().year
        if (settings.data.value.profile.maxHeartRateOr(year) != old.maxHeartRateOr(year))
            recalculateAll()
    }

    /** The other workouts of the same kind that say what is usual, the latest thirty. */
    suspend fun before(row: WorkoutRow): List<WorkoutRow> =
        store.workouts().filter { it.sport == row.sport && it.id != row.id }.take(30)

    // Days

    /** Days that are over don't change any more, and one is a thousand rows. */
    private val past = ConcurrentHashMap<LocalDate, DayResult>()
    private var pastProfile: Profile? = null

    /** Minutes from another device, which may have been away for days. */
    suspend fun putMinutes(rows: List<MinuteRow>) {
        store.putMinutes(rows)
        rows
            .map {
                Instant.ofEpochSecond(it.minute * 60).atZone(ZoneId.systemDefault()).toLocalDate()
            }
            .toSet()
            .forEach(past::remove)
    }

    private suspend fun kept(date: LocalDate, today: LocalDate): DayResult {
        val profile = profile()
        if (profile != pastProfile) past.clear()
        pastProfile = profile
        // The watch may still send the last days again.
        val old = date.isBefore(today.minusDays(3))
        return past[date]?.takeIf { old } ?: day(date).also { if (old) past[date] = it }
    }

    /** What [day], which is today, will probably have used at midnight. */
    suspend fun expected(day: DayResult): Expected? =
        withContext(Dispatchers.Default) {
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            val resting = profile().restingEnergy(today.year) ?: return@withContext null
            val before =
                (1L..28).map { today.minusDays(it) }.map { it.dayOfWeek to kept(it, today) }
            expectedEnergy(day, today.dayOfWeek, before, now.hour * 60 + now.minute, resting)
        }

    /** Every day from [from] to today, in pieces: a year takes a moment. */
    fun history(from: LocalDate): Flow<List<Pair<LocalDate, DayResult>>> = flow {
        val today = LocalDate.now()
        val first =
            store.firstMinute()?.let {
                Instant.ofEpochSecond(it * 60).atZone(ZoneId.systemDefault()).toLocalDate()
            } ?: today
        val all = ArrayDeque<Pair<LocalDate, DayResult>>()
        var date = today
        while (!date.isBefore(maxOf(from, first))) {
            val day = kept(date, today)
            if (day.measured) all.addFirst(date to day)
            date = date.minusDays(1)
            if (all.size % 30 == 0) emit(all.toList())
        }
        emit(all.toList())
    }
        .flowOn(Dispatchers.Default)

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

            // An import brings its own value of the day.
            val resting =
                restingHeartRate(rows.filter { it.minute >= start && it.source != Source.IMPORT })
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
            strain(date)
        }
        look(today.minusDays(days).firstMinute())
    }

    /**
     * How fast the heart beat on a day while awake and still, and for how long it was clearly
     * faster than on the days before. The days have to come in their order.
     */
    suspend fun strain(date: LocalDate) {
        val start = date.firstMinute()
        val end = date.plusDays(1).firstMinute()
        val day = date.toEpochDay()
        val slept =
            listOfNotNull(store.night(day), store.night(day + 1)).map {
                it.start - WAKING..it.stop + WAKING
            } + store.asleep(start).filter { it.start < end }.map { it.start..it.stop }
        val trained =
            store.recordingsBetween((start - 24 * 60) * 60_000, end * 60_000).map {
                it.startedAt / 60_000..(it.startedAt + it.durationMs) / 60_000 + RECOVERING
            } + store.detectedBetween(start, end).map { it.start..it.stop + RECOVERING }
        val rows = store.minutes(start - 15, end).map { it.toMinute() }
        val still =
            withContext(Dispatchers.Default) {
                stillHeart(rows, slept + trained).filterKeys { it >= start }
            }
        val own = usualStill(still) ?: return
        val time = start * 60_000
        val before =
            store
                .bodyBetween(
                    BodyKind.STILL_HEART.name,
                    date.minusDays(14).firstMinute() * 60_000,
                    time,
                )
                .map { it.value }
        store.putBody(
            listOfNotNull(
                BodyRow(BodyKind.STILL_HEART.name, time, own, "own"),
                if (before.size < 5) null
                else
                    BodyRow(
                        BodyKind.RAISED_HEART.name,
                        time,
                        raisedMinutes(still, median(before)).toDouble(),
                        "own",
                    ),
            )
        )
    }

    /** How ready the body was on each day since [from], as far as it was measured. */
    fun watchReadiness(from: LocalDate): Flow<Map<LocalDate, Readiness>> {
        val since = from.minusDays(31)
        return store
            .watchSigns(since.firstMinute() * 60_000)
            .combine(store.watchNightsFrom(since.toEpochDay())) { rows, nights ->
                readinessOf(rows, nights, from)
            }
            .flowOn(Dispatchers.Default)
    }

    private fun readinessOf(
        rows: List<BodyRow>,
        nights: List<NightRow>,
        from: LocalDate,
    ): Map<LocalDate, Readiness> {
        val asleep = nights.associate { it.day to it.toNight().asleep }
        val byKind =
            rows.groupBy { it.kind }.mapValues { (_, all) -> all.associateBy { dayOf(it.time) } }
        val unwell = byKind[BodyKind.UNWELL.name].orEmpty().keys
        fun signs(day: Long): List<Away> = SIGNS.mapNotNull { (sign, kind) ->
            val known = byKind[kind.name].orEmpty()
            val now = known[day] ?: return@mapNotNull null
            // Two devices have two opinions of the same heart. Only like is compared with like.
            away(
                sign,
                now.value,
                (day - 30 until day).mapNotNull { before ->
                    known[before]
                        ?.takeIf { (it.origin == "watch") == (now.origin == "watch") }
                        ?.value
                },
            )
        }
        val result = mutableMapOf<LocalDate, Readiness>()
        var before = signs(from.toEpochDay() - 1)
        for (day in from.toEpochDay()..LocalDate.now().toEpochDay()) {
            val now = signs(day)
            val slept = (day - 30 until day).mapNotNull { asleep[it]?.toDouble() }
            readiness(
                    now,
                    before,
                    asleep[day],
                    if (slept.size < 14) null else median(slept).toLong(),
                    day in unwell,
                    day - 1 in unwell,
                )
                ?.let { result[LocalDate.ofEpochDay(day)] = it }
            before = now
        }
        return result
    }

    /** The user says how they feel, which counts more than anything measured. */
    suspend fun sayUnwell(date: LocalDate, unwell: Boolean) {
        val time = date.firstMinute() * 60_000
        if (unwell) store.putBody(listOf(BodyRow(BodyKind.UNWELL.name, time, 1.0, "hand")))
        else store.deleteBody(BodyKind.UNWELL.name, time)
    }

    /** What is known about the weather and the place of a workout. */
    suspend fun surroundings(row: WorkoutRow): SurroundingsRow? {
        val middle = row.startedAt + row.durationMs / 2
        return store.surroundings(middle - NEAR_MS, middle + NEAR_MS).minByOrNull {
            abs(it.time - middle)
        }
    }

    /** Walks and runs nobody recorded, since a minute. One may go on after midnight. */
    private suspend fun look(since: Long) {
        val now = nowMinute()
        val rows = store.minutes(since, now + 1).map { it.toMinute() }
        val recordings = store.recordingsBetween((since - 24 * 60) * 60_000, now * 60_000)
        for (found in detect(rows)) {
            // Not while it still goes on, and not what was recorded anyway.
            if (found.to > now - 5) continue
            val from = found.from * 60_000
            val length = found.to * 60_000 - from
            if (recordings.any { mostlyAtOnce(it.startedAt, it.durationMs, from, length) }) continue
            lock.withLock {
                // The rest of a walk may arrive later, for example from the watch.
                val known = store.detectedBetween(found.from, found.to)
                if (known.any { it.answer != OPEN || it.sport == Sport.RIDE.name }) return@withLock
                if (known.any { it.start <= found.from && it.stop >= found.to }) return@withLock
                database.withTransaction {
                    known.forEach { store.removeDetected(it.start) }
                    store.putDetected(
                        DetectedRow(
                            found.from,
                            found.to,
                            found.sport.name,
                            found.steps,
                            found.metres,
                        )
                    )
                }
            }
        }
    }

    /** A ride somebody noticed. A stop of up to ten minutes doesn't end it. */
    suspend fun noticeRide(from: Long, to: Long) = lock.withLock {
        val length = (to - from) * 60_000
        val recorded =
            store.recordingsBetween((from - 24 * 60) * 60_000, to * 60_000).any {
                mostlyAtOnce(it.startedAt, it.durationMs, from * 60_000, length)
            }
        if (recorded) return@withLock
        val before = store.openRide(from - 10)?.takeIf { it.start <= from }
        // Rough ground looks like steps.
        withdraw(from * 60_000, length, except = Sport.RIDE)
        if (before != null) store.extendDetected(before.start, maxOf(before.stop, to))
        else if (store.detected(from)?.answer in setOf(null, WITHDRAWN))
            store.putDetected(DetectedRow(from, to, Sport.RIDE.name, 0, 0.0))
    }

    /**
     * Makes workouts of the walks and runs that were noticed, unless the user wants to be asked. It
     * waits half an hour for a recording, and some hours for a watch that is out of reach.
     */
    suspend fun addNoticed() {
        if (!settings.data.value.addNoticed) return
        val now = nowMinute()
        val watch = store.lastMinute(Source.WATCH.key.toString()) ?: 0
        for (row in store.openDetected(now - 2 * 24 * 60, now - 30)) {
            // The watch was worn, and may still know more about it.
            if (watch in now - 24 * 60 until row.stop && now - row.stop < 6 * 60) continue
            val kept = keep(row)?.takeIf { it.new } ?: continue
            val workout = store.workout(kept.workout) ?: continue
            // Somebody forgot to start again after a stop, or stopped too early.
            val near =
                neighbours(workout).firstOrNull {
                    it.kind == workout.kind && gap(it, workout) <= 10 * 60_000L
                } ?: continue
            join(near.id, workout.id)
        }
    }

    /** The workout of something noticed, and whether it had to be made. */
    data class Kept(val workout: String, val new: Boolean)

    /**
     * Turns a walk nobody recorded into a workout, from the minutes. It has no route. When a
     * recording of it arrived in the meantime, that one is the workout.
     */
    suspend fun keep(detected: DetectedRow): Kept? {
        var start = detected.startedAt
        var stop = start + detected.durationMs
        val recorded = store.recordingsBetween(start - 24 * 3_600_000L, stop)
        val same = recorded.filter {
            mostlyAtOnce(it.startedAt, it.durationMs, start, detected.durationMs)
        }
        if (same.isNotEmpty()) {
            store.answer(detected.start, WITHDRAWN)
            // One the user deleted doesn't come back this way.
            return same
                .firstOrNull { store.workout(it.workout)?.deleted == false }
                ?.let { Kept(it.workout, new = false) }
        }
        // Someone pressed start late or stopped early: only the rest is new.
        for (row in recorded) {
            val end = row.startedAt + row.durationMs
            if (row.startedAt >= stop || end <= start) continue
            if (row.startedAt <= start) start = (end + 59_999) / 60_000 * 60_000
            else stop = row.startedAt / 60_000 * 60_000
        }
        if (stop - start < 10 * 60_000) {
            store.answer(detected.start, WITHDRAWN)
            return null
        }
        val part = (stop - start).toDouble() / detected.durationMs
        val minutes = store.minutes(start / 60_000, stop / 60_000).map { it.toMinute() }
        val heart = mutableListOf<Sample>()
        val steps = mutableListOf<Sample>()
        var sum = 0
        for ((time, group) in minutes.groupBy { it.minute * 60_000 - start }.toSortedMap()) {
            group
                .filter { it.heartRate != null }
                .minByOrNull { it.source.ordinal }
                ?.let {
                    heart += Sample(time, it.heartRate!!.toDouble(), it.source)
                }
            if (detected.sport == Sport.RIDE.name) continue
            val most = group.maxBy { it.steps }
            sum += most.steps
            steps += Sample(time + 60_000, sum.toDouble(), most.source)
        }
        val info =
            RecordingInfo(
                RecordingInfo.NOTICED + detected.start,
                // Whoever counted most of it. Rides are noticed by the phone.
                steps.groupingBy { it.source }.eachCount().maxByOrNull { it.value }?.key
                    ?: Source.PHONE,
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
        store.answer(detected.start, KEPT)
        if (detected.metres > 0) {
            store.setRecordedMetres(info.id, detected.metres * part)
            recalculate(workout)
        }
        return Kept(workout, new = true)
    }

    companion object {
        const val FOLDER = "recordings"
        private const val OPEN = 0
        private const val KEPT = 1
        private const val WITHDRAWN = 3
        private val SIGNS =
            mapOf(
                NightSign.VARIABILITY to BodyKind.VARIABILITY,
                NightSign.RESTING to BodyKind.RESTING_HEART_RATE,
                NightSign.BREATHING to BodyKind.BREATHING,
                NightSign.TEMPERATURE to BodyKind.SKIN_TEMPERATURE,
                NightSign.OXYGEN to BodyKind.OXYGEN,
            )
        /** Minutes around a sleep that belong to neither. */
        private const val WAKING = 15
        /** Minutes until the heart is calm again after a workout. */
        private const val RECOVERING = 30
        private const val NEAR_MS = 90 * 60_000L
        /** Longer than that, and nobody is still running. */
        private const val RESUME_WITHIN_MS = 30 * 60_000L
        // It only holds the context of the application, which lives as long.
        @SuppressLint("StaticFieldLeak") @Volatile private var instance: Library? = null

        fun of(context: Context): Library =
            instance ?: synchronized(this) { instance ?: Library(context).also { instance = it } }
    }
}
