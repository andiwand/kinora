package at.stefl.kinora.core

import java.io.InputStream
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/*
 * The part of a Google Takeout that comes from Google Health (Fitbit before). See "Google Takeout"
 * in spec/data.md for what is taken and what is left.
 */

private val MARK = Char(0xFEFF).toString()
private const val ZERO = '0'.code.toByte()
private const val NINE = '9'.code.toByte()
private const val COMMA = ','.code.toByte()

/** Calls [row] with the columns of each line by name. Fields in quotes may have line breaks. */
fun readCsv(input: InputStream, row: (Map<String, String>) -> Unit) {
    val reader = input.bufferedReader()
    var names: List<String>? = null
    var fields = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false

    fun endLine() {
        fields += field.toString()
        field.clear()
        val done = fields
        fields = mutableListOf()
        if (done.size == 1 && done[0].isEmpty()) return
        val known = names
        if (known == null) names = done.map { it.removePrefix(MARK).trim() }
        else row(known.zip(done).toMap())
    }

    var next = reader.read()
    while (next >= 0) {
        val c = next.toChar()
        next = reader.read()
        when {
            quoted && c == '"' && next == '"'.code -> {
                field.append('"')
                next = reader.read()
            }
            c == '"' -> quoted = !quoted
            quoted -> field.append(c)
            c == ',' -> {
                fields += field.toString()
                field.clear()
            }
            c == '\n' -> endLine()
            c != '\r' -> field.append(c)
        }
    }
    if (field.isNotEmpty() || fields.isNotEmpty()) endLine()
}

/** UTC in milliseconds, or null when it is no time. */
fun timeOf(text: String?): Long? =
    try {
        text
            ?.takeIf { it.isNotBlank() }
            ?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
    } catch (_: DateTimeParseException) {
        null
    }

fun interface SampleTaker {
    /** [values] is used again for the next line. */
    fun take(time: Long, values: DoubleArray, source: String)
}

/**
 * Reads lines of "time,number,…,source". There are thirty million of them in two years of heart
 * rate, so this makes no object for a line. Numbers that are missing are NaN.
 */
fun readSamples(input: InputStream, columns: Int, taker: SampleTaker) {
    val buffer = ByteArray(64 * 1024)
    var line = ByteArray(1024)
    var length = 0
    val values = DoubleArray(columns)
    var day = 0L
    val dayText = ByteArray(10)
    var source = ""
    var sourceBytes = ByteArray(0)

    fun number(from: Int, to: Int): Int {
        var n = 0
        for (i in from until to) {
            if (line[i] !in ZERO..NINE) return -1
            n = n * 10 + (line[i] - ZERO)
        }
        return n
    }

    fun decimal(from: Int, to: Int): Double {
        if (from >= to) return Double.NaN
        var digits = 0L
        var scale = 1L
        var point = false
        val minus = line[from] == '-'.code.toByte()
        for (i in (if (minus) from + 1 else from) until to) {
            val c = line[i]
            if (c == '.'.code.toByte() && !point) point = true
            else if (c in ZERO..NINE && digits < Long.MAX_VALUE / 100) {
                digits = digits * 10 + (c - ZERO)
                if (point) scale *= 10
            } else
                return String(line, from, to - from, Charsets.US_ASCII).toDoubleOrNull()
                    ?: Double.NaN
        }
        return (if (minus) -digits else digits).toDouble() / scale
    }

    fun end() {
        if (length > 0 && line[length - 1] == '\r'.code.toByte()) length--
        // 2026-12-24T06:46:00Z, with or without milliseconds. The first line has names instead.
        if (length < 20 || line[0] !in ZERO..NINE) return
        if (!(0 until 10).all { line[it] == dayText[it] }) {
            val year = number(0, 4)
            val month = number(5, 7)
            val date = number(8, 10)
            if (year < 0 || month !in 1..12 || date !in 1..31) return
            day = LocalDate.of(year, month, 1).toEpochDay() + date - 1
            line.copyInto(dayText, 0, 0, 10)
        }
        val seconds = number(11, 13) * 3600L + number(14, 16) * 60 + number(17, 19)
        var at = 19
        var millis = 0
        if (line[at] == '.'.code.toByte()) {
            var unit = 100
            at++
            while (at < length && line[at] in ZERO..NINE) {
                millis += (line[at] - ZERO) * unit
                unit /= 10
                at++
            }
        }
        if (at >= length || line[at] != 'Z'.code.toByte()) return
        at += 2
        for (i in 0 until columns) {
            var to = at
            while (to < length && line[to] != COMMA) to++
            values[i] = decimal(at, minOf(to, length))
            at = to + 1
        }
        val size = (length - at).coerceAtLeast(0)
        if (size != sourceBytes.size || !(0 until size).all { line[at + it] == sourceBytes[it] }) {
            sourceBytes = if (size == 0) ByteArray(0) else line.copyOfRange(at, at + size)
            source = sourceBytes.decodeToString()
        }
        taker.take(day * 86_400_000 + seconds * 1000 + millis, values, source)
    }

    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        for (i in 0 until count) {
            val c = buffer[i]
            if (c == '\n'.code.toByte()) {
                end()
                length = 0
            } else {
                if (length == line.size) line = line.copyOf(length * 2)
                line[length++] = c
            }
        }
    }
    end()
}

/** Counts of phone and watch for the same steps, minute by minute. */
class MinuteCounts(private val size: Int) {
    private val bySource = mutableMapOf<String, FloatArray>()

    fun add(minute: Int, value: Double, source: String) {
        if (minute !in 0 until size || value.isNaN()) return
        bySource.getOrPut(source) { FloatArray(size) }[minute] += value.toFloat()
    }

    /** They saw the same steps: in each quarter of an hour the one that saw more counts. */
    fun best(): FloatArray {
        val all = bySource.values.toList()
        if (all.size < 2) return all.firstOrNull() ?: FloatArray(size)
        val best = FloatArray(size)
        for (from in 0 until size step 15) {
            val to = minOf(from + 15, size)
            val most = all.maxBy { one -> (from until to).sumOf { one[it].toDouble() } }
            most.copyInto(best, from, from, to)
        }
        return best
    }
}

/** A workout as Google Health lists it. Its samples are in other files. */
data class Exercise(
    val id: String,
    val name: String,
    val start: Long,
    val stop: Long,
    val metres: Double?,
)

fun exerciseOf(row: Map<String, String>): Exercise? {
    val start = timeOf(row["exercise_start"]) ?: return null
    val stop = timeOf(row["exercise_end"])?.takeIf { it > start } ?: return null
    if (row["deletion_reason"].orEmpty().let { it.isNotEmpty() && it != "UNSPECIFIED" }) return null
    val millimetres =
        listOf(
                "tracker_total_distance_mm",
                "summary_distance_mm",
                "manually_logged_total_distance_mm",
            )
            .firstNotNullOfOrNull { row[it]?.toDoubleOrNull()?.takeIf { mm -> mm > 0 } }
    return Exercise(
        row["exercise_id"]?.takeIf { id -> id.isNotEmpty() && id.all { it.isLetterOrDigit() } }
            ?: return null,
        row["activity_name"].orEmpty(),
        start,
        stop,
        millimetres?.div(1000),
    )
}

/**
 * The watch calls most runs a "Structured Workout". Then steps and speed tell what it was.
 *
 * @param cadence steps per minute, null when unknown
 * @param speed metres per second, null when unknown
 */
fun sportOf(name: String, cadence: Double?, speed: Double?): Sport {
    val lower = name.lowercase()
    return when {
        "run" in lower || "treadmill" in lower -> Sport.RUN
        "walk" in lower -> Sport.WALK
        "hik" in lower -> Sport.HIKE
        "bik" in lower || "cycl" in lower || "spinning" in lower -> Sport.RIDE
        listOf("strength", "weights", "circuit", "crossfit").any { it in lower } -> Sport.STRENGTH
        "structured" !in lower -> Sport.OTHER
        cadence != null && cadence >= 140 -> Sport.RUN
        // Pauses pull the cadence down, and without steps it may be a ride.
        speed != null && speed in 2.0..6.5 && (cadence == null || cadence >= 90) -> Sport.RUN
        cadence != null && cadence >= 50 -> Sport.WALK
        else -> Sport.OTHER
    }
}

/** Puts a workout together from the samples in many files. They come in order of time. */
class ExerciseSamples(val exercise: Exercise) {
    private val track = mutableListOf<TrackPoint>()
    private val streams = mutableMapOf<Stream, MutableList<Sample>>()
    private var counter: String? = null
    private var steps = 0.0
    private var walked = 0.0

    private fun at(time: Long): Long? =
        (time - exercise.start).takeIf { time in exercise.start..exercise.stop }

    fun point(time: Long, latitude: Double, longitude: Double, altitude: Double) {
        if (latitude.isNaN() || longitude.isNaN()) return
        track +=
            TrackPoint(
                at(time) ?: return,
                latitude,
                longitude,
                altitude.takeIf { !it.isNaN() },
                null,
            )
    }

    fun sample(stream: Stream, time: Long, value: Double) {
        if (value.isNaN()) return
        streams.getOrPut(stream) { mutableListOf() } +=
            Sample(at(time) ?: return, value, Source.IMPORT)
    }

    /** What was walked since the last one. Of two devices only the first counts. */
    fun pace(time: Long, steps: Double, metres: Double, source: String) {
        if (at(time) == null || source != (counter ?: source)) return
        counter = source
        if (!steps.isNaN()) this.steps += steps
        if (!metres.isNaN()) walked += metres
        sample(Stream.STEPS, time, this.steps)
    }

    /**
     * @param minutely the steps of a minute since 1970, for a workout without its own, and
     * @param metresOf its metres. A walk that the watch noticed only has these.
     * @param zone where it was, unless the file says so.
     */
    fun finish(
        zone: String = "Z",
        metresOf: (Long) -> Double = { 0.0 },
        minutely: (Long) -> Double,
    ): Exchanged {
        val duration = exercise.stop - exercise.start
        if (steps == 0.0) {
            streams.remove(Stream.STEPS)
            // Whole minutes only. A sample stands at the end of its minute.
            for (minute in (exercise.start + 59_999) / 60_000 until exercise.stop / 60_000) {
                steps += minutely(minute)
                walked += metresOf(minute)
                sample(Stream.STEPS, (minute + 1) * 60_000, steps)
            }
        }
        val cadence = (steps / (duration / 60_000.0)).takeIf { steps > 0 }
        val metres = exercise.metres ?: walked.takeIf { it > 0 }
        val sport = sportOf(exercise.name, cadence, metres?.div(duration / 1000.0))
        // A watch on a handlebar counts steps too.
        if (!sport.onFoot || steps == 0.0) streams.remove(Stream.STEPS)
        val info =
            RecordingInfo(
                "google-${exercise.id}",
                Source.IMPORT,
                sport,
                exercise.start,
                zone,
            )
        return Exchanged(
            Recording(info, track, streams, listOf(Mark(duration, MarkType.END))),
            if (sport.onFoot) metres else exercise.metres,
        )
    }
}

data class Slept(val id: String, val start: Long, val stop: Long)

fun sleepOf(row: Map<String, String>): Slept? {
    val start = timeOf(row["sleep_start"]) ?: return null
    val stop = timeOf(row["sleep_end"])?.takeIf { it > start } ?: return null
    return Slept(row["sleep_id"] ?: return null, start, stop)
}

/**
 * The sleep a stage belongs to, and the stage. Null for what is no phase: some nights only have
 * "asleep".
 */
fun stageOf(row: Map<String, String>): Pair<String, PhaseSpan>? {
    val phase =
        when (row["sleep_stage_type"]) {
            "AWAKE" -> Phase.AWAKE
            "LIGHT" -> Phase.LIGHT
            "DEEP" -> Phase.DEEP
            "REM" -> Phase.DREAM
            else -> return null
        }
    val start = timeOf(row["sleep_stage_start"]) ?: return null
    val stop = timeOf(row["sleep_stage_end"]) ?: return null
    // To the nearest minute, so that one still begins where the other ends.
    val span = PhaseSpan((start + 30_000) / 60_000, (stop + 30_000) / 60_000, phase)
    if (span.to <= span.from) return null
    return (row["sleep_id"] ?: return null) to span
}

/** Weather as it was. The code is that of the World Meteorological Organization (WMO 4677). */
data class Sky(
    val celsius: Double,
    val feelsLike: Double? = null,
    val humidity: Double? = null,
    /** Metres per second. */
    val wind: Double? = null,
    val code: Int? = null,
)

fun skyOf(row: Map<String, String>): Sky? {
    fun value(name: String) = row["current weather conditions $name"]?.toDoubleOrNull()
    val clouds = value("cloud cover percent")
    // The kind of rain is always there, also when none falls.
    val wet = (value("precipitation chance percent") ?: 0.0) >= 50
    val kind = row["current weather conditions precipitation type"].orEmpty()
    val code =
        when {
            wet && "RAIN" in kind && "SNOW" in kind -> 68
            wet && "SNOW" in kind -> 71
            wet && "RAIN" in kind -> 61
            clouds == null -> null
            clouds < 20 -> 0
            clouds < 70 -> 2
            else -> 3
        }
    return Sky(
        value("temperature celsius") ?: return null,
        value("feels like temperature celsius"),
        value("humidity percent"),
        value("wind speed millimeters per second")?.div(1000),
        code,
    )
}

enum class SkyKind {
    CLEAR,
    PARTLY,
    CLOUDY,
    FOG,
    DRIZZLE,
    RAIN,
    SLEET,
    SNOW,
    THUNDER,
}

fun kindOf(code: Int): SkyKind? =
    when (code) {
        0,
        1 -> SkyKind.CLEAR
        2 -> SkyKind.PARTLY
        3 -> SkyKind.CLOUDY
        45,
        48 -> SkyKind.FOG
        in 51..55 -> SkyKind.DRIZZLE
        in 61..65,
        in 80..82 -> SkyKind.RAIN
        56,
        57,
        in 66..69 -> SkyKind.SLEET
        in 71..77,
        85,
        86 -> SkyKind.SNOW
        in 95..99 -> SkyKind.THUNDER
        else -> null
    }
