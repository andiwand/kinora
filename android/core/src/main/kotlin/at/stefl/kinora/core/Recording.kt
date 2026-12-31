package at.stefl.kinora.core

import java.io.BufferedReader
import java.io.Closeable
import java.io.Reader
import java.io.Writer

enum class Sport(
    /** The fastest speed in m/s that is still believable, to throw out jumps of the GPS. */
    val fastest: Double,
    /** Energy per kilogram and hour when there is no heart rate. */
    val met: Double,
    val onFoot: Boolean,
) {
    RUN(12.0, 9.8, true),
    WALK(5.0, 3.5, true),
    HIKE(6.0, 6.0, true),
    RIDE(30.0, 7.0, false),
    STRENGTH(5.0, 5.0, false),
    OTHER(60.0, 5.0, false),
}

/** What measured a value. The order is the order of trust for heart rate. */
enum class Source(val key: Char) {
    STRAP('s'),
    WATCH('w'),
    PHONE('p'),
    IMPORT('i');

    companion object {
        fun of(key: Char) = entries.firstOrNull { it.key == key }
    }
}

enum class Stream(val key: Char) {
    /** Beats per minute. */
    HEART_RATE('h'),
    /** One beat-to-beat interval in milliseconds. */
    BEAT_INTERVAL('b'),
    /** Steps since the start of the recording. */
    STEPS('s'),
    /** Air pressure in hectopascal. */
    PRESSURE('p'),
    /** How long the foot stays on the ground in one step, in milliseconds. */
    CONTACT('c'),
    /** How far the body goes up and down in one step, in metres. */
    BOUNCE('o'),
    /** The cog of an electronic shifting, 1 is the largest. 0: not known from here on. */
    REAR_GEAR('r'),
    /** The chainring, counted as the bike does. 0: not known from here on. */
    FRONT_GEAR('f'),
    /** How full the battery of the shifting is, in percent. */
    SHIFTER_BATTERY('a');

    companion object {
        fun of(key: Char) = entries.firstOrNull { it.key == key }
    }
}

data class Sample(val timeMs: Long, val value: Double, val source: Source)

enum class MarkType {
    PAUSE,
    RESUME,
    LAP,
    END,
}

data class Mark(val timeMs: Long, val type: MarkType)

data class RecordingInfo(
    val id: String,
    val source: Source,
    val sport: Sport,
    /** UTC in milliseconds. All other times count from here. */
    val startedAt: Long,
    val zone: String,
) {
    /** Nobody pressed record: it was put together from the steps of the day. */
    val noticed: Boolean
        get() = id.startsWith(NOTICED)

    companion object {
        const val NOTICED = "detected-"
    }
}

/** The laps of one recording, from its start to its end, and the workout they followed. */
data class LapPart(val from: Long, val to: Long, val laps: List<Long>, val planned: String?) {
    fun moved(byMs: Long) = LapPart(from + byMs, to + byMs, laps.map { it + byMs }, planned)
}

/** What one device captured in one workout. Never changed after the end. */
data class Recording(
    val info: RecordingInfo,
    val track: List<TrackPoint> = emptyList(),
    val streams: Map<Stream, List<Sample>> = emptyMap(),
    val marks: List<Mark> = emptyList(),
    /**
     * The planned workout that was followed, as [readWorkout] reads it. Each step began with a lap.
     */
    val planned: String? = null,
    /** Set when several recordings were put together: laps count in each of them alone. */
    val merged: List<LapPart>? = null,
) {
    val lapParts: List<LapPart>
        get() =
            merged
                ?: listOf(
                    LapPart(
                        0,
                        durationMs,
                        marks.filter { it.type == MarkType.LAP }.map { it.timeMs },
                        planned,
                    )
                )

    /** The end, or the last sign of life when the recording was cut off. */
    val durationMs: Long
        get() =
            marks.lastOrNull { it.type == MarkType.END }?.timeMs
                ?: maxOf(
                    track.lastOrNull()?.timeMs ?: 0,
                    streams.values.maxOfOrNull { it.lastOrNull()?.timeMs ?: 0 } ?: 0,
                    marks.lastOrNull()?.timeMs ?: 0,
                )

    /** The stretches between a pause and the next resume, or the end. */
    fun pauses(): List<LongRange> {
        val pauses = mutableListOf<LongRange>()
        var from: Long? = null
        for (mark in marks) {
            when (mark.type) {
                MarkType.PAUSE -> if (from == null) from = mark.timeMs
                MarkType.RESUME,
                MarkType.END -> {
                    from?.let { pauses += it..mark.timeMs }
                    from = null
                }
                MarkType.LAP -> {}
            }
        }
        from?.let { if (durationMs > it) pauses += it..durationMs }
        return pauses
    }
}

private const val MAGIC = "kinora-recording"
private const val VERSION = 1

/**
 * Writes a recording line by line while it happens. See "File" in spec/data.md: a file that was cut
 * off anywhere can still be read up to its last whole line.
 */
class RecordingWriter(
    private val out: Writer,
    info: RecordingInfo,
    /** Goes on with a file that has its first line already. */
    append: Boolean = false,
) : Closeable {
    init {
        if (!append)
            line(
                MAGIC,
                VERSION,
                info.id,
                info.source.key,
                info.sport.name,
                info.startedAt,
                info.zone.filter { !it.isWhitespace() }.ifEmpty { "Z" },
            )
        flush()
    }

    fun point(p: TrackPoint) =
        line('g', p.timeMs, p.latitude, p.longitude, p.altitude ?: "-", p.accuracy ?: "-")

    fun sample(stream: Stream, s: Sample) = line(stream.key, s.timeMs, s.value, s.source.key)

    fun mark(mark: Mark) {
        line('m', mark.timeMs, mark.type.name)
        flush()
    }

    fun planned(workout: String) {
        line('w', 0, workout.replace('\n', ' '))
        flush()
    }

    fun flush() = out.flush()

    override fun close() = out.close()

    private fun line(vararg fields: Any) {
        out.write(fields.joinToString(" ", postfix = "\n"))
    }
}

/** Reads a recording. Lines it doesn't know are skipped, so a newer app can write more. */
fun readRecording(reader: Reader): Recording? {
    val text = BufferedReader(reader).readText()
    // Without a line break at the end the last line may be cut inside a number.
    val lines = text.substring(0, text.lastIndexOf('\n') + 1).lineSequence()
    val head = lines.firstOrNull()?.split(' ') ?: return null
    if (head.size < 7 || head[0] != MAGIC || head[1].toIntOrNull() != VERSION) return null
    val info =
        RecordingInfo(
            id = head[2],
            source = head[3].singleOrNull()?.let(Source::of) ?: return null,
            sport = Sport.entries.firstOrNull { it.name == head[4] } ?: Sport.OTHER,
            startedAt = head[5].toLongOrNull() ?: return null,
            zone = head[6],
        )
    val track = mutableListOf<TrackPoint>()
    val streams = mutableMapOf<Stream, MutableList<Sample>>()
    val marks = mutableListOf<Mark>()
    var planned: String? = null
    for (line in lines.drop(1)) {
        val f = line.split(' ')
        if (f.size < 3 || f[0].length != 1) continue
        val time = f[1].toLongOrNull() ?: continue
        when (val key = f[0][0]) {
            'g' -> {
                if (f.size < 6) continue
                val latitude = f[2].toDoubleOrNull() ?: continue
                val longitude = f[3].toDoubleOrNull() ?: continue
                track +=
                    TrackPoint(
                        time,
                        latitude,
                        longitude,
                        f[4].toDoubleOrNull(),
                        f[5].toDoubleOrNull(),
                    )
            }
            'w' -> planned = f.drop(2).joinToString(" ")
            'm' -> MarkType.entries.firstOrNull { it.name == f[2] }?.let { marks += Mark(time, it) }
            else -> {
                val stream = Stream.of(key) ?: continue
                val value = f[2].toDoubleOrNull() ?: continue
                val source = f.getOrNull(3)?.singleOrNull()?.let(Source::of) ?: continue
                streams.getOrPut(stream) { mutableListOf() } += Sample(time, value, source)
            }
        }
    }
    return Recording(info, track, streams, marks, planned)
}
