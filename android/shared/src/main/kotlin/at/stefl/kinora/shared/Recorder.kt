package at.stefl.kinora.shared

import android.location.Location
import android.os.SystemClock
import android.util.Log
import at.stefl.kinora.core.Coach
import at.stefl.kinora.core.Cue
import at.stefl.kinora.core.Gears
import at.stefl.kinora.core.LiveStats
import at.stefl.kinora.core.LiveTrack
import at.stefl.kinora.core.Mark
import at.stefl.kinora.core.MarkType
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Progress
import at.stefl.kinora.core.Recording
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.RecordingWriter
import at.stefl.kinora.core.Sample
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stats
import at.stefl.kinora.core.Stream
import at.stefl.kinora.core.TrackPoint
import at.stefl.kinora.core.progress
import at.stefl.kinora.core.writeWorkout
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

data class LiveSplit(val number: Int, val timeMs: Long, val differenceMs: Long?)

/** A lap, or in strength training a set or the rest after it. */
data class LiveLap(val number: Int, val timeMs: Long, val metres: Double)

data class LiveState(
    val info: RecordingInfo,
    val distance: Double = 0.0,
    val speed: Double? = null,
    val heartRate: Int? = null,
    val heartRateSource: Source? = null,
    /** Metres, or null before the first position. */
    val accuracy: Float? = null,
    /** Null as long as nothing counts them. */
    val steps: Int? = null,
    val paused: Boolean = false,
    /** Where the clock stands when it is paused, else what to take from the running clock. */
    val pausedAt: Long? = null,
    val pausedMs: Long = 0,
    val lap: Int = 1,
    val split: LiveSplit? = null,
    val splits: List<LiveSplit> = emptyList(),
    val laps: List<LiveLap> = emptyList(),
    /** Where the lap under way began: time without pauses, and metres. */
    val lapStartMs: Long = 0,
    val lapStartMetres: Double = 0.0,
    /** Where the kilometre under way began. */
    val splitStartMs: Long = 0,
    val stats: Stats = Stats(),
    /** The workout to follow. Each lap is one of its steps. */
    val plan: PlannedWorkout? = null,
    /** The user has an electronic shifting, connected or not. */
    val shifter: Boolean = false,
    /** Null as long as it isn't known. */
    val gears: Gears? = null,
    val shifterBattery: Int? = null,
    /** The storage is full: not everything is written. */
    val failing: Boolean = false,
    private val startedAt: Long = SystemClock.elapsedRealtime(),
) {
    /** The time without pauses. */
    fun activeMs(now: Long = SystemClock.elapsedRealtime()): Long =
        (pausedAt ?: (now - startedAt)) - pausedMs

    /** The step under way, or null without a plan and after its end. */
    fun progress(active: Long): Progress? = plan?.let {
        progress(it, lap, active - lapStartMs, distance - lapStartMetres)
    }
}

/**
 * One workout while it happens, on either device: writes every sample to the file at once and keeps
 * the numbers for the screen. Safe to call from any thread. Times are those of
 * [SystemClock.elapsedRealtime].
 */
class Recorder
private constructor(
    private val library: Library,
    val info: RecordingInfo,
    private val started: Long,
    private val out: RecordingWriter,
    before: Recording?,
    planned: PlannedWorkout?,
    profile: Profile? = null,
) {
    private val source = info.source
    private val track = LiveTrack(info.sport)
    private val stats =
        LiveStats(profile ?: library.settings.data.value.profile, LocalDate.now().year)
    private val plan = planned ?: before?.planned?.let(::workoutOf)
    private val coach =
        Coach(library.settings.data.value.profile.maxHeartRateOr(LocalDate.now().year))
    private val state = MutableStateFlow(LiveState(info, plan = plan, startedAt = started))
    val live: StateFlow<LiveState> = state

    private var lastFlush = 0L
    private var lastStrap = -60_000L
    private var lastHeart = 0L
    private var firstSteps: Long? = null
    /** What was counted before the app was cut off. */
    private var stepsBefore = 0
    /** Reads its own file again, and must not write it a second time. */
    private var replaying = false
    private var nextSplit = 1000.0
    private var splitStart = 0L
    private var lastSplitMs: Long? = null
    private var lastBattery: Int? = null
    private var finished = false

    init {
        if (before != null) replay(before)
    }

    /** Brings the numbers for the screen back to where the file ends. */
    private fun replay(before: Recording) {
        replaying = true
        val events = mutableListOf<Pair<Long, () -> Unit>>()
        before.track.forEach { events += it.timeMs to { position(it) } }
        for ((stream, samples) in before.streams) for (s in samples) {
            val at = started + s.timeMs
            when (stream) {
                Stream.HEART_RATE ->
                    events += s.timeMs to { heartRate(s.value.toInt(), s.source, at = at) }
                Stream.STEPS -> events += s.timeMs to { steps(s.value.toLong(), at) }
                Stream.PRESSURE -> events += s.timeMs to { pressure(s.value, at) }
                Stream.BEAT_INTERVAL,
                Stream.CONTACT,
                Stream.BOUNCE,
                // Which gear it is in now, only the shifting itself can say.
                Stream.REAR_GEAR,
                Stream.FRONT_GEAR,
                Stream.SHIFTER_BATTERY -> Unit
            }
        }
        for (mark in before.marks) {
            events +=
                mark.timeMs to
                    {
                        when (mark.type) {
                            MarkType.PAUSE -> pause(mark.timeMs)
                            MarkType.RESUME -> resume(mark.timeMs)
                            MarkType.LAP -> lap(mark.timeMs)
                            MarkType.END -> Unit
                        }
                    }
        }
        firstSteps = 0
        events.sortedBy { it.first }.forEach { it.second() }
        stepsBefore = state.value.steps ?: 0
        firstSteps = null
        // A kilometre from before is no news.
        state.value = state.value.copy(split = null)
        replaying = false
        // Nobody listened to the shifting since.
        for (stream in listOf(Stream.REAR_GEAR, Stream.FRONT_GEAR)) if (
            (before.streams[stream]?.lastOrNull()?.value ?: 0.0) > 0
        )
            record { out.sample(stream, Sample(before.durationMs, 0.0, source)) }
    }

    private fun now() = SystemClock.elapsedRealtime() - started

    private inline fun record(write: () -> Unit) {
        synchronized(this) {
            if (finished) return
            try {
                write()
                // At most five seconds are lost in a crash.
                if (!replaying && now() - lastFlush > 5000) {
                    out.flush()
                    lastFlush = now()
                }
            } catch (e: IOException) {
                // The storage is full. What is on it stays, and there may be room again later.
                Log.w("Kinora", "writing", e)
                state.value = state.value.copy(failing = true)
            }
        }
    }

    /** A bundle of values came at once: the last of it shouldn't wait for the next one. */
    fun flush() = record {
        out.flush()
        lastFlush = now()
    }

    /** The weight may only be known from a scale or another app, not from the settings. */
    suspend fun learnWeight() {
        val profile = library.profile()
        synchronized(this) { stats.profile = profile }
    }

    fun location(location: Location) = record {
        val time = location.elapsedRealtimeNanos / 1_000_000 - started
        // The first position is often an old one.
        if (time < 0) return@record
        val point =
            TrackPoint(
                time,
                location.latitude,
                location.longitude,
                if (location.hasMslAltitude()) location.mslAltitudeMeters
                else if (location.hasAltitude()) location.altitude else null,
                if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            )
        position(point)
    }

    private fun position(point: TrackPoint) = record {
        if (!replaying) out.point(point)
        val accuracy = point.accuracy?.toFloat() ?: 0f
        if (state.value.paused) {
            state.value = state.value.copy(accuracy = accuracy)
            return@record
        }
        track.add(point)
        val speed = track.speed(point.timeMs)
        if (accuracy <= 30) stats.position(point.latitude, point.longitude, point.altitude, speed)
        var next =
            state.value.copy(
                distance = track.distance,
                speed = speed,
                stats = stats.stats,
                accuracy = accuracy,
            )
        if (track.distance >= nextSplit) {
            // The watch brings positions in bundles while its screen is off.
            val active = next.activeMs(started + point.timeMs)
            val length = active - splitStart
            val split =
                LiveSplit((nextSplit / 1000).toInt(), length, lastSplitMs?.let { length - it })
            next = next.copy(split = split, splits = next.splits + split, splitStartMs = active)
            lastSplitMs = length
            splitStart = active
            nextSplit += 1000.0
        }
        state.value = next
    }

    fun heartRate(
        rate: Int,
        from: Source,
        intervalsMs: List<Double> = emptyList(),
        at: Long = SystemClock.elapsedRealtime(),
    ) = record {
        val time = at - started
        if (rate !in 25..240 || time < 0) return@record
        if (!replaying) {
            out.sample(Stream.HEART_RATE, Sample(time, rate.toDouble(), from))
            for (interval in intervalsMs) out.sample(
                Stream.BEAT_INTERVAL,
                Sample(time, interval, from),
            )
        }
        if (from == Source.STRAP) lastStrap = time
        // The strap knows better, as long as it talks.
        if (from == Source.STRAP || time - lastStrap > 10_000) {
            lastHeart = time
            if (!state.value.paused) stats.heartRate(time, rate)
            state.value =
                state.value.copy(heartRate = rate, heartRateSource = from, stats = stats.stats)
        }
    }

    /** [total] counts from any point in the past, for example since the device started. */
    fun steps(total: Long, at: Long = SystemClock.elapsedRealtime()) = record {
        if (at < started) return@record
        val first = firstSteps ?: total.also { firstSteps = it }
        val steps = stepsBefore + (total - first).toInt()
        if (!replaying) out.sample(Stream.STEPS, Sample(at - started, steps.toDouble(), source))
        if (!state.value.paused) stats.steps(at - started, steps)
        state.value = state.value.copy(steps = steps, stats = stats.stats)
    }

    fun pressure(hectopascal: Double, at: Long = SystemClock.elapsedRealtime()) = record {
        if (at < started) return@record
        if (!replaying) out.sample(Stream.PRESSURE, Sample(at - started, hectopascal, source))
        if (!state.value.paused) stats.pressure(hectopascal)
        state.value = state.value.copy(stats = stats.stats)
    }

    /** Running form, which only the watch can feel. */
    fun form(stream: Stream, value: Double, at: Long) = record {
        if (at >= started) out.sample(stream, Sample(at - started, value, source))
    }

    /** The user has an electronic shifting: its page is there from the start. */
    fun expectShifter() = record { state.value = state.value.copy(shifter = true) }

    /** What the shifting says. Null for [gears] when it is out of reach: nothing is guessed. */
    fun shifter(gears: Gears?, battery: Int?) = record {
        val time = now()
        val last = state.value
        fun write(stream: Stream, value: Int?, before: Int?) {
            if (value != before) out.sample(stream, Sample(time, (value ?: 0).toDouble(), source))
        }
        write(Stream.REAR_GEAR, gears?.rear, last.gears?.rear)
        write(Stream.FRONT_GEAR, gears?.front, last.gears?.front)
        if (battery != null && battery != lastBattery) {
            out.sample(Stream.SHIFTER_BATTERY, Sample(time, battery.toDouble(), source))
            lastBattery = battery
        }
        state.value = last.copy(gears = gears, shifterBattery = battery)
    }

    /** On a full storage the mark is lost, but the buttons and the steps still work. */
    private fun mark(at: Long, type: MarkType) {
        if (replaying) return
        try {
            out.mark(Mark(at, type))
        } catch (e: IOException) {
            Log.w("Kinora", "writing", e)
            state.value = state.value.copy(failing = true)
        }
    }

    fun pause() = pause(now())

    private fun pause(at: Long) = record {
        if (state.value.paused) return@record
        mark(at, MarkType.PAUSE)
        track.pause()
        stats.pause()
        state.value =
            state.value.copy(
                paused = true,
                pausedAt = at,
                speed = null,
                stats = stats.stats,
            )
    }

    fun resume() = resume(now())

    private fun resume(at: Long) = record {
        val since = state.value.pausedAt ?: return@record
        mark(at, MarkType.RESUME)
        track.pause()
        state.value =
            state.value.copy(
                paused = false,
                pausedAt = null,
                pausedMs = state.value.pausedMs + at - since,
            )
    }

    fun lap() = lap(now())

    /**
     * Called every second with a plan: goes on to the next step when one is done, and returns what
     * is worth saying. A step begins where the one before had to end, so nothing adds up.
     */
    fun tick(): List<Cue> =
        synchronized(this) {
            if (plan == null || finished || state.value.paused) return emptyList()
            while (true) {
                val now = now()
                val live = state.value
                val active = live.activeMs(started + now)
                val progress = live.progress(active)
                if (progress == null || !progress.over)
                    return coach.look(progress, active, live.speed, live.heartRate)
                // The leftovers are negative by as much as it went too far.
                lap(now + (progress.leftMs ?: 0), live.distance + (progress.leftMetres ?: 0.0))
            }
            @Suppress("UNREACHABLE_CODE") emptyList()
        }

    private fun lap(at: Long, metres: Double = state.value.distance) = record {
        mark(at, MarkType.LAP)
        val live = state.value
        val active = live.activeMs(started + at)
        val lap = LiveLap(live.lap, active - live.lapStartMs, metres - live.lapStartMetres)
        state.value =
            live.copy(
                lap = live.lap + 1,
                laps = live.laps + lap,
                lapStartMs = active,
                lapStartMetres = metres,
            )
    }

    /**
     * Called every few seconds: what a source said last isn't true for ever. A strap can lose its
     * battery, and GPS the sky.
     */
    fun expire() = record {
        val now = now()
        val live = state.value
        val rate = live.heartRate.takeIf { now - lastHeart < 30_000 }
        stats.expire(now)
        state.value =
            live.copy(
                heartRate = rate,
                heartRateSource = live.heartRateSource.takeIf { rate != null },
                speed = if (live.paused) null else track.speed(now),
                stats = stats.stats,
            )
    }

    /** Closes the file. What doesn't fit on a full storage is lost, what is on it is not. */
    private fun close(end: Boolean): Boolean =
        synchronized(this) {
            if (finished) return false
            finished = true
            try {
                if (end) out.mark(Mark(now(), MarkType.END))
                out.close()
            } catch (e: IOException) {
                Log.w("Kinora", "closing", e)
            }
            true
        }

    /** Ends the recording and returns its workout. */
    suspend fun finish(): String? {
        // Another recording may follow in the same workout, and the gear ends with this one.
        shifter(null, null)
        if (!close(end = true)) return null
        library.ended(info.id)
        return library.addEnded(info.id)
    }

    /** Ends the recording without keeping it. */
    suspend fun discard() {
        if (!close(end = false)) return
        library.discard(info.id)
        library.ended(info.id)
    }

    companion object {
        fun start(
            library: Library,
            sport: Sport,
            source: Source,
            planned: PlannedWorkout? = null,
        ): Recorder {
            val info = library.newRecording(sport, source)
            val started = SystemClock.elapsedRealtime()
            val out = library.writer(info)
            val plan = planned?.takeIf { it.steps.isNotEmpty() }
            plan?.let { out.planned(writeWorkout(it)) }
            val recorder = Recorder(library, info, started, out, null, plan)
            library.began(info.id, started)
            return recorder
        }

        /** Goes on with a recording that a crash cut off. The time in between is a gap in it. */
        suspend fun resume(library: Library, cut: Interrupted): Recorder? {
            library.claim(cut.id)
            library.repeated()
            val before = library.read(cut.id)
            if (before == null) {
                library.ended(cut.id)
                return null
            }
            val profile = library.profile()
            return withContext(Dispatchers.Default) {
                Recorder(
                    library,
                    before.info,
                    cut.started,
                    library.reopen(before.info),
                    before,
                    null,
                    profile,
                )
            }
        }
    }
}
