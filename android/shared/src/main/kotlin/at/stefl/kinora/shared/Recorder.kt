package at.stefl.kinora.shared

import android.location.Location
import android.os.SystemClock
import at.stefl.kinora.core.LiveStats
import at.stefl.kinora.core.LiveTrack
import at.stefl.kinora.core.Mark
import at.stefl.kinora.core.MarkType
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.Sample
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stats
import at.stefl.kinora.core.Stream
import at.stefl.kinora.core.TrackPoint
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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
    val steps: Int = 0,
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
    private val startedAt: Long = SystemClock.elapsedRealtime(),
) {
    /** The time without pauses. */
    fun activeMs(now: Long = SystemClock.elapsedRealtime()): Long =
        (pausedAt ?: (now - startedAt)) - pausedMs
}

/**
 * One workout while it happens, on either device: writes every sample to the file at once and keeps
 * the numbers for the screen. Safe to call from any thread. Times are those of
 * [SystemClock.elapsedRealtime].
 */
class Recorder(private val library: Library, sport: Sport, private val source: Source) {
    val info = library.newRecording(sport, source)
    private val started = SystemClock.elapsedRealtime()
    private val out = library.writer(info)
    private val track = LiveTrack(sport)
    private val stats = LiveStats(library.settings.data.value.profile, LocalDate.now().year)
    private val state = MutableStateFlow(LiveState(info, startedAt = started))
    val live: StateFlow<LiveState> = state

    private var lastFlush = 0L
    private var lastStrap = -60_000L
    private var firstSteps: Long? = null
    private var nextSplit = 1000.0
    private var splitStart = 0L
    private var lastSplitMs: Long? = null
    private var finished = false

    private fun now() = SystemClock.elapsedRealtime() - started

    private inline fun record(write: () -> Unit) {
        synchronized(this) {
            if (finished) return
            write()
            // At most five seconds are lost in a crash.
            if (now() - lastFlush > 5000) {
                out.flush()
                lastFlush = now()
            }
        }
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
        out.point(point)
        if (state.value.paused) {
            state.value = state.value.copy(accuracy = location.accuracy)
            return@record
        }
        track.add(point)
        val speed = track.speed(time)
        if (location.accuracy <= 30)
            stats.position(point.latitude, point.longitude, point.altitude, speed)
        var next =
            state.value.copy(
                distance = track.distance,
                speed = speed,
                stats = stats.stats,
                accuracy = location.accuracy,
            )
        if (track.distance >= nextSplit) {
            // The watch brings positions in bundles while its screen is off.
            val active = next.activeMs(location.elapsedRealtimeNanos / 1_000_000)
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
        out.sample(Stream.HEART_RATE, Sample(time, rate.toDouble(), from))
        for (interval in intervalsMs) out.sample(Stream.BEAT_INTERVAL, Sample(time, interval, from))
        if (from == Source.STRAP) lastStrap = time
        // The strap knows better, as long as it talks.
        if (from == Source.STRAP || time - lastStrap > 10_000) {
            if (!state.value.paused) stats.heartRate(time, rate)
            state.value =
                state.value.copy(heartRate = rate, heartRateSource = from, stats = stats.stats)
        }
    }

    /** [total] counts from any point in the past, for example since the device started. */
    fun steps(total: Long, at: Long = SystemClock.elapsedRealtime()) = record {
        if (at < started) return@record
        val first = firstSteps ?: total.also { firstSteps = it }
        val steps = (total - first).toInt()
        out.sample(Stream.STEPS, Sample(at - started, steps.toDouble(), source))
        if (!state.value.paused) stats.steps(at - started, steps)
        state.value = state.value.copy(steps = steps, stats = stats.stats)
    }

    fun pressure(hectopascal: Double, at: Long = SystemClock.elapsedRealtime()) = record {
        if (at < started) return@record
        out.sample(Stream.PRESSURE, Sample(at - started, hectopascal, source))
        if (!state.value.paused) stats.pressure(hectopascal)
        state.value = state.value.copy(stats = stats.stats)
    }

    fun pause() = record {
        if (state.value.paused) return@record
        out.mark(Mark(now(), MarkType.PAUSE))
        track.pause()
        stats.pause()
        state.value =
            state.value.copy(
                paused = true,
                pausedAt = now(),
                speed = null,
                stats = stats.stats,
            )
    }

    fun resume() = record {
        val at = state.value.pausedAt ?: return@record
        out.mark(Mark(now(), MarkType.RESUME))
        track.pause()
        state.value =
            state.value.copy(
                paused = false,
                pausedAt = null,
                pausedMs = state.value.pausedMs + now() - at,
            )
    }

    fun lap() = record {
        out.mark(Mark(now(), MarkType.LAP))
        val live = state.value
        val active = live.activeMs()
        val lap = LiveLap(live.lap, active - live.lapStartMs, live.distance - live.lapStartMetres)
        state.value =
            live.copy(
                lap = live.lap + 1,
                laps = live.laps + lap,
                lapStartMs = active,
                lapStartMetres = live.distance,
            )
    }

    /** Ends the recording and returns its workout. */
    suspend fun finish(): String? {
        synchronized(this) {
            if (finished) return null
            finished = true
            out.mark(Mark(now(), MarkType.END))
            out.close()
        }
        return library.add(info.id)
    }

    /** Ends the recording without keeping it. */
    suspend fun discard() {
        synchronized(this) {
            finished = true
            out.close()
        }
        library.discard(info.id)
    }
}
