package at.stefl.kinora.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

enum class Sex {
    FEMALE,
    MALE,
}

/** The person. Unknown values stay null, and what needs them isn't calculated. */
data class Profile(
    val sex: Sex? = null,
    val birthYear: Int? = null,
    val heightCm: Double? = null,
    val weightKg: Double? = null,
    val maxHeartRate: Int? = null,
    val restingHeartRate: Int? = null,
    /** The highest one seen in workouts. It only counts when the user gave none. */
    val measuredMaxHeartRate: Int? = null,
) {
    fun age(year: Int): Int? = birthYear?.let { year - it }

    /**
     * What the user gave. Else the average for the age (Tanaka 2001), or what was measured when
     * that is more: nobody knows whether an easy run came close to the limit.
     */
    fun maxHeartRateOr(year: Int): Int? =
        maxHeartRate ?: listOfNotNull(usualMaxHeartRate(year), measuredMaxHeartRate).maxOrNull()

    fun usualMaxHeartRate(year: Int): Int? = age(year)?.let { (208 - 0.7 * it).roundToInt() }

    /** Energy at rest in kcal per day (Mifflin-St Jeor). */
    fun restingEnergy(year: Int): Double? {
        val weight = weightKg ?: return null
        val height = heightCm ?: return null
        val age = age(year) ?: return null
        return 10 * weight + 6.25 * height - 5 * age + if (sex == Sex.MALE) 5 else -161
    }
}

data class Split(val number: Int, val distance: Double, val timeMs: Long, val heartRate: Int?) {
    /** Seconds per kilometre. */
    val pace: Double
        get() = timeMs / distance
}

/** One moment of a workout, everything on one clock. */
data class Moment(
    val timeMs: Long,
    val distance: Double,
    val speed: Double?,
    val heartRate: Double?,
    val altitude: Double?,
    /** Steps per minute. */
    val cadence: Double? = null,
    /** Metres of one step. */
    val stepLength: Double? = null,
    /** Milliseconds on the ground in one step. */
    val contact: Double? = null,
    /** Metres up and down in one step. */
    val bounce: Double? = null,
)

data class Lap(
    val timeMs: Long,
    val distance: Double,
    val heartRate: Int?,
    /** What the plan wanted, when there was one. */
    val planned: PlannedWorkout.Placed?,
) {
    val speed: Double?
        get() = if (timeMs > 5_000 && distance > 20) distance / (timeMs / 1000.0) else null
}

data class WorkoutResult(
    val durationMs: Long,
    /** Without pauses and without standing still. */
    val movingMs: Long,
    val distance: Double,
    val climbed: Double?,
    val averageHeartRate: Int?,
    val highestHeartRate: Int?,
    val heartRateSource: Source?,
    val steps: Int?,
    /** Averages while moving, as in [Moment]. */
    val cadence: Double?,
    val stepLength: Double?,
    val contact: Double?,
    val bounce: Double?,
    val energy: Double?,
    val load: Double?,
    /** Milliseconds in each of the five zones. */
    val zonesMs: List<Long>,
    val splits: List<Split>,
    val moments: List<Moment>,
    val track: List<CorrectedPoint>,
    /** Empty when nobody pressed the lap button and no plan was followed. */
    val laps: List<Lap> = emptyList(),
    /** Null when no electronic shifting was connected. */
    val shifting: Shifting? = null,
) {
    /** Metres per second while moving. */
    val averageSpeed: Double
        get() = if (movingMs > 0) distance / (movingMs / 1000.0) else 0.0
}

/** The lower ends of zones 2 to 5, as a part of the maximum heart rate. */
private val ZONE_EDGES = doubleArrayOf(0.6, 0.7, 0.8, 0.9)

/** Where zones 2 to 5 begin, in beats per minute. */
fun zoneStarts(maxHeartRate: Int): List<Double> = ZONE_EDGES.map { it * maxHeartRate }

/** 0 (very easy) to 4 (very hard). */
fun zoneOf(heartRate: Double, maxHeartRate: Int): Int = ZONE_EDGES.count {
    heartRate >= it * maxHeartRate
}

/**
 * For every stretch of time the best source that has something to say. A worse one only fills the
 * gaps of a better one.
 */
fun chooseHeartRate(samples: List<Sample>, gapMs: Long = 10_000): List<Sample> {
    var chosen = emptyList<Sample>()
    for (source in Source.entries) {
        val own =
            samples.filter { it.source == source && it.value in 25.0..240.0 }.sortedBy { it.timeMs }
        if (own.isEmpty()) continue
        if (chosen.isEmpty()) {
            chosen = own
            continue
        }
        val times = chosen.map { it.timeMs }
        val fill = own.filter { s ->
            val i = times.binarySearch(s.timeMs).let { if (it < 0) -it - 1 else it }
            val next = times.getOrNull(i)?.let { it - s.timeMs } ?: Long.MAX_VALUE
            val before = times.getOrNull(i - 1)?.let { s.timeMs - it } ?: Long.MAX_VALUE
            min(next, before) > gapMs / 2
        }
        chosen = (chosen + fill).sortedBy { it.timeMs }
    }
    return chosen
}

/** Recordings made at the same time, and those before and after them. */
fun <T> stretches(recordings: List<T>, span: (T) -> LongRange): List<List<T>> {
    val all = mutableListOf<MutableList<T>>()
    var until = Long.MIN_VALUE
    for (recording in recordings.sortedBy { span(it).first }) {
        if (all.isEmpty() || span(recording).first >= until) all += mutableListOf(recording)
        else all.last() += recording
        until = maxOf(until, span(recording).last)
    }
    return all
}

/** After a break of this length nobody was on the way in between. */
private const val BREAK_MS = 5 * 60_000L

/** Puts recordings of one workout on the clock of the first and into one. */
fun merge(recordings: List<Recording>): Recording =
    // Before the devices are mixed: two of them never agree on the height.
    stretches(recordings.map { it.copy(track = settled(it.track)) }) {
            it.info.startedAt..it.info.startedAt + it.durationMs
        }
        .map(::together)
        .reduce(::oneAfterTheOther)

/**
 * GPS needs up to a minute until it knows the height, and says something else before: often 30 m
 * too much, or 0. What comes before the last jump nobody can climb is taken away.
 */
private fun settled(track: List<TrackPoint>): List<TrackPoint> {
    val start = track.firstOrNull()?.timeMs ?: return track
    val jump =
        track.indices
            .filter { track[it].altitude != null && track[it].timeMs - start <= 120_000 }
            .zipWithNext()
            .lastOrNull { (a, b) ->
                val seconds = abs(track[b].timeMs - track[a].timeMs) / 1000.0
                abs(track[b].altitude!! - track[a].altitude!!) > 2 * seconds + 2
            }
            ?.second ?: return track
    return track.mapIndexed { i, p -> if (i < jump) p.copy(altitude = null) else p }
}

/** A longer time in between is a pause. In a shorter one the app was started again on the way. */
private fun oneAfterTheOther(first: Recording, next: Recording): Recording {
    val shift = next.info.startedAt - first.info.startedAt
    val streams = first.streams.toMutableMap()
    for ((stream, samples) in next.streams) {
        val before = streams[stream].orEmpty()
        // Two barometers never agree.
        if (
            stream == Stream.PRESSURE &&
                before.isNotEmpty() &&
                before.last().source != samples.firstOrNull()?.source
        )
            continue
        val counted = if (stream == Stream.STEPS) before.maxOfOrNull { it.value } ?: 0.0 else 0.0
        streams[stream] =
            before + samples.map { it.copy(timeMs = it.timeMs + shift, value = it.value + counted) }
    }
    val marks = first.marks.filter { it.type != MarkType.END }.toMutableList()
    val paused = marks.lastOrNull { it.type != MarkType.LAP }?.type == MarkType.PAUSE
    if (!paused && shift - first.durationMs > BREAK_MS)
        marks += Mark(first.durationMs, MarkType.PAUSE)
    if (paused || shift - first.durationMs > BREAK_MS) marks += Mark(shift, MarkType.RESUME)
    marks += next.marks.map { it.copy(timeMs = it.timeMs + shift) }
    if (marks.none { it.type == MarkType.END }) marks += Mark(shift + next.durationMs, MarkType.END)
    val longer = if (next.durationMs > first.durationMs) next else first
    return Recording(
        first.info.copy(sport = longer.info.sport),
        first.track + next.track.map { it.copy(timeMs = it.timeMs + shift) },
        streams,
        marks,
        first.planned ?: next.planned,
        first.lapParts + next.lapParts.map { it.moved(shift) },
    )
}

private val ALONE =
    setOf(
        Stream.STEPS,
        Stream.PRESSURE,
        Stream.REAR_GEAR,
        Stream.FRONT_GEAR,
        Stream.SHIFTER_BATTERY,
    )

/** Recordings of the same time, from several devices. */
private fun together(recordings: List<Recording>): Recording {
    val ordered = recordings.sortedBy { it.info.startedAt }
    val first = ordered.first()
    if (ordered.size == 1) return first
    fun shift(recording: Recording) = recording.info.startedAt - first.info.startedAt

    // The watch leads: it is on the body, and its buttons are the ones at hand. After a restart
    // one device can have several parts.
    val leading =
        if (ordered.any { it.info.source == Source.WATCH }) Source.WATCH else first.info.source
    val lead = ordered.filter { it.info.source == leading }

    val streams = mutableMapOf<Stream, List<Sample>>()
    for (stream in Stream.entries) {
        // Counts are never added across devices, and two barometers never agree: one device alone.
        // Two that listen to the same shifting would count every shift twice.
        val alone = stream in ALONE
        val having = ordered.filter { it.streams[stream]?.isNotEmpty() == true }
        val from =
            if (!alone) having
            else {
                val source =
                    leading.takeIf { s -> having.any { it.info.source == s } }
                        ?: having.firstOrNull()?.info?.source
                val own = having.filter { it.info.source == source }
                // Two services that know the same workout, and not two parts of one device.
                if (source != Source.IMPORT) own
                else listOf(own.maxBy { it.streams.getValue(stream).size })
            }
        if (from.isEmpty()) continue
        var before = 0.0
        streams[stream] =
            from
                .flatMap { recording ->
                    val own =
                        recording.streams.getValue(stream).map {
                            it.copy(
                                timeMs = it.timeMs + shift(recording),
                                value = it.value + before,
                            )
                        }
                    // Each part counts its steps from zero.
                    if (stream == Stream.STEPS) before = own.maxOf { it.value }
                    own
                }
                .sortedBy { it.timeMs }
    }

    // Who followed a plan knows the steps, also when the other device leads.
    val guide =
        lead.takeIf { parts -> parts.any { it.planned != null } }
            ?: ordered
                .firstOrNull { it.planned != null }
                ?.info
                ?.source
                ?.let { source ->
                    ordered.filter { it.info.source == source }
                }
            ?: lead

    val marks = mutableListOf<Mark>()
    for (part in lead) {
        // Cut off in a pause, which is over when the next part begins.
        if (marks.lastOrNull { it.type != MarkType.LAP }?.type == MarkType.PAUSE)
            marks += Mark(shift(part), MarkType.RESUME)
        marks +=
            part.marks
                .filter { it.type != MarkType.END }
                .map { it.copy(timeMs = it.timeMs + shift(part)) }
    }
    marks += pausesAfter(lead.maxOf { it.durationMs + shift(it) }, marks, ordered, ::shift)
    marks += Mark(ordered.maxOf { it.durationMs + shift(it) }, MarkType.END)
    return Recording(
        first.info.copy(sport = lead.first().info.sport),
        ordered
            .flatMap { part -> part.track.map { it.copy(timeMs = it.timeMs + shift(part)) } }
            .sortedBy { it.timeMs },
        streams,
        marks,
        guide.firstNotNullOfOrNull { it.planned },
        guide.flatMap { part -> part.lapParts.map { it.moved(shift(part)) } },
    )
}

/**
 * Who stops the watch first, which takes a pause, may go on with the phone alone. From [end] on,
 * where the leading device stopped, the pauses are those of the one that recorded longest.
 */
private fun pausesAfter(
    end: Long,
    before: List<Mark>,
    recordings: List<Recording>,
    shift: (Recording) -> Long,
): List<Mark> {
    fun List<Mark>.paused() = lastOrNull { it.type != MarkType.LAP }?.type == MarkType.PAUSE
    // An import knows no pauses, and often ends a little later.
    val longest =
        recordings
            .filter { it.info.source != Source.IMPORT && !it.info.noticed }
            .maxByOrNull { it.durationMs + shift(it) }
            ?.takeIf { it.durationMs + shift(it) > end } ?: return emptyList()
    val (past, later) =
        longest.marks
            .filter { it.type == MarkType.PAUSE || it.type == MarkType.RESUME }
            .map { it.copy(timeMs = it.timeMs + shift(longest)) }
            .partition { it.timeMs <= end }
    val now =
        when (past.paused()) {
            before.paused() -> emptyList()
            true -> listOf(Mark(end, MarkType.PAUSE))
            false -> listOf(Mark(end, MarkType.RESUME))
        }
    return now + later
}

/** Do two recordings show the same workout? See "Recordings" in spec/data.md. */
fun sameWorkout(a: RecordingInfo, aMs: Long, b: RecordingInfo, bMs: Long): Boolean {
    if (a.id == b.id) return true
    // The same device can't do two workouts at once, but it can be restarted. Two services one
    // imports from may well know the same workout.
    if (a.source == b.source && a.source != Source.IMPORT && !a.noticed && !b.noticed) return false
    val foot = setOf(Sport.RUN, Sport.WALK, Sport.HIKE)
    val fits =
        a.sport == b.sport ||
            a.sport == Sport.OTHER ||
            b.sport == Sport.OTHER ||
            (a.sport in foot && b.sport in foot)
    if (!fits) return false
    return mostlyAtOnce(a.startedAt, aMs, b.startedAt, bMs)
}

/** Do two stretches of time share more than half of the shorter one? */
fun mostlyAtOnce(aStart: Long, aMs: Long, bStart: Long, bMs: Long): Boolean {
    val overlap = min(aStart + aMs, bStart + bMs) - maxOf(aStart, bStart)
    return overlap > 0 && overlap * 2 > min(aMs, bMs)
}

/**
 * The heart rate of the day is one value a minute, and a workout counts a value for seconds only.
 * So for something noticed each value stands for its whole minute.
 */
fun wholeMinutes(recording: Recording): Recording {
    if (!recording.info.noticed) return recording
    val heart = recording.streams[Stream.HEART_RATE] ?: return recording
    val end = recording.durationMs
    val filled = heart.flatMap { s ->
        (0L until 60_000 step 10_000).map { s.copy(timeMs = s.timeMs + it) }
    }
    return recording.copy(
        streams = recording.streams + (Stream.HEART_RATE to filled.filter { it.timeMs <= end })
    )
}

fun analyse(recording: Recording, profile: Profile, year: Int): WorkoutResult {
    val duration = recording.durationMs
    val pauses = recording.pauses()
    val pausedMs = pauses.sumOf { it.last - it.first }
    fun paused(time: Long) = pauses.any { time > it.first && time < it.last }

    val track = correctTrack(recording.track, recording.info.sport, pauses)
    val heart =
        chooseHeartRate(recording.streams[Stream.HEART_RATE].orEmpty()).filter {
            !paused(it.timeMs)
        }
    val pressure = recording.streams[Stream.PRESSURE].orEmpty().filter { !paused(it.timeMs) }
    // The barometer sees a staircase; the GPS doesn't. Tie its level to the GPS.
    val altitudes: List<Pair<Long, Double>> =
        if (pressure.size > 10) {
            val raw = pressure.map { it.timeMs to altitudeOf(it.value) }
            // Only where both know something: one of them may have begun much later.
            val known =
                track
                    .filter { it.timeMs in raw.first().first..raw.last().first }
                    .mapNotNull { p -> p.altitude?.let { p.timeMs to it } }
            val beside =
                if (known.isEmpty()) emptyList()
                else raw.filter { it.first in known.first().first..known.last().first }
            val offset =
                if (beside.isEmpty()) 0.0
                else known.map { it.second }.average() - beside.map { it.second }.average()
            smooth(raw.map { (time, value) -> time to value + offset }, 10_000)
        } else smooth(track.mapNotNull { p -> p.altitude?.let { p.timeMs to it } }, 30_000)

    val distance = track.lastOrNull()?.distance ?: 0.0
    var standingMs = 0L
    track.zipWithNext { a, b ->
        val dt = b.timeMs - a.timeMs
        if (!b.afterGap && b.speed == 0.0) standingMs += dt
    }
    val moving = (duration - pausedMs - standingMs).coerceAtLeast(0)

    val max = profile.maxHeartRateOr(year)
    val zones = LongArray(5)
    var beats = 0.0
    var beatsMs = 0L
    var load = 0.0
    var energy = 0.0
    val weight = profile.weightKg
    val age = profile.age(year)
    heart.zipWithNext { a, b ->
        val dt = (b.timeMs - a.timeMs).coerceAtMost(15_000)
        beats += a.value * dt
        beatsMs += dt
        if (max != null) {
            zones[zoneOf(a.value, max)] += dt
            val rest = profile.restingHeartRate ?: 60
            val part = ((a.value - rest) / (max - rest)).coerceIn(0.0, 1.0)
            // Training impulse (Banister): minutes, weighted by how hard they were.
            load +=
                dt / 60_000.0 *
                    part *
                    0.64 *
                    exp((if (profile.sex == Sex.FEMALE) 1.67 else 1.92) * part)
        }
        if (weight != null && age != null)
            energy += (energyPerMinute(a.value, weight, age, profile.sex) * dt / 60_000.0)
    }
    // Too little heart rate to stand for the whole workout.
    val covered = beatsMs > (duration - pausedMs) * 0.6
    val kcal =
        when {
            covered && energy > 0 -> energy * (duration - pausedMs) / beatsMs
            weight != null -> recording.info.sport.met * weight * moving / 3_600_000.0
            else -> null
        }

    val steps = recording.streams[Stream.STEPS]?.lastOrNull()?.value?.roundToInt()
    // On a bike or in the gym the counter counts something else.
    val onFoot = recording.info.sport.onFoot
    val cadences =
        if (onFoot) cadences(recording.streams[Stream.STEPS].orEmpty(), pauses) else emptyList()
    val cadence =
        steps
            ?.takeIf { onFoot && it > 0 && moving > 60_000 }
            ?.let { it - countedInPauses(recording.streams.getValue(Stream.STEPS), pauses) }
            ?.takeIf { it > 0 }
            ?.let { it / (moving / 60_000.0) }
    val speed = if (moving > 0) distance / (moving / 1000.0) else 0.0
    fun form(stream: Stream, range: ClosedFloatingPointRange<Double>) =
        recording.streams[stream]
            .orEmpty()
            .filter { onFoot && it.value in range && !paused(it.timeMs) }
            .map { it.timeMs to it.value }
            .sortedBy { it.first }
    val contacts = form(Stream.CONTACT, 80.0..1000.0)
    val bounces = form(Stream.BOUNCE, 0.01..0.3)
    return WorkoutResult(
        durationMs = duration,
        movingMs = moving,
        distance = distance,
        climbed = if (altitudes.size > 10) climbed(altitudes, pauses) else null,
        averageHeartRate = if (beatsMs > 0) (beats / beatsMs).roundToInt() else null,
        highestHeartRate = highest(heart)?.roundToInt(),
        heartRateSource = heart.groupingBy { it.source }.eachCount().maxByOrNull { it.value }?.key,
        steps = steps,
        cadence = cadence,
        stepLength = if (cadence == null) null else stepLength(speed, cadence),
        contact = contacts.average(),
        bounce = bounces.average(),
        energy = kcal,
        load = if (covered && max != null) load else null,
        zonesMs = zones.toList(),
        splits = splits(track, heart, pauses),
        moments = moments(duration, track, heart, altitudes, cadences, contacts, bounces),
        track = track,
        laps = laps(recording, pauses, track, heart),
        shifting = shiftingOf(recording),
    )
}

private fun laps(
    recording: Recording,
    pauses: List<LongRange>,
    track: List<CorrectedPoint>,
    heart: List<Sample>,
): List<Lap> {
    val parts = recording.lapParts
    if (parts.all { it.laps.isEmpty() }) return emptyList()
    val distances = track.map { it.timeMs to it.distance }
    fun way(time: Long) =
        if (distances.isEmpty() || time <= distances.first().first) 0.0
        else at(distances, time, 60_000) ?: distances.last { it.first <= time }.second
    return parts.flatMap { part ->
        val steps =
            try {
                part.planned?.let(::readWorkout)?.steps.orEmpty()
            } catch (_: PlanException) {
                // A newer app may write what this one can't read.
                emptyList()
            }
        val edges = listOf(part.from) + part.laps + part.to
        edges.zipWithNext().mapIndexedNotNull { i, (from, to) ->
            val paused = pauses.sumOf {
                (minOf(it.last, to) - maxOf(it.first, from)).coerceAtLeast(0)
            }
            val time = to - from - paused
            // The end right after a lap is no lap.
            if (time < 1000) return@mapIndexedNotNull null
            val beats = heart.filter { it.timeMs in from..to }
            Lap(
                time,
                (way(to) - way(from)).coerceAtLeast(0.0),
                if (beats.size < 3) null else beats.map { it.value }.average().roundToInt(),
                steps.getOrNull(i),
            )
        }
    }
}

/** What the counter went on by while the workout was paused. */
private fun countedInPauses(steps: List<Sample>, pauses: List<LongRange>): Double {
    val sorted = steps.sortedBy { it.timeMs }
    fun until(time: Long) = sorted.lastOrNull { it.timeMs <= time }?.value ?: 0.0
    return pauses.sumOf { (until(it.last) - until(it.first)).coerceAtLeast(0.0) }
}

private fun List<Pair<Long, Double>>.average(): Double? =
    if (size < 10) null else sumOf { it.second } / size

/** Metres of one step, or null when it can't be one. */
fun stepLength(speed: Double, cadence: Double): Double? =
    if (cadence < 40) null else (speed / (cadence / 60)).takeIf { it in 0.2..2.5 }

/**
 * Steps per minute along the way, from a counter that only grows. Each value covers ten seconds.
 */
fun cadences(steps: List<Sample>, pauses: List<LongRange> = emptyList()): List<Pair<Long, Double>> {
    val sorted = steps.sortedBy { it.timeMs }
    val result = mutableListOf<Pair<Long, Double>>()
    var from = 0
    for (to in 1 until sorted.size) {
        val end = sorted[to]
        // The shortest stretch that is long enough.
        while (from + 1 < to && end.timeMs - sorted[from + 1].timeMs >= 10_000) from++
        val start = sorted[from]
        val length = end.timeMs - start.timeMs
        if (length !in 5_000..90_000 || end.value < start.value) continue
        if (pauses.any { it.first < end.timeMs && it.last > start.timeMs }) continue
        val rate = (end.value - start.value) * 60_000 / length
        if (rate <= 260) result += (start.timeMs + end.timeMs) / 2 to rate
    }
    return result
}

/**
 * The highest heart rate that was held for some seconds. A single value can be a slip of the
 * sensor. With one value every now and then there is nothing to compare it with.
 */
private fun highest(heart: List<Sample>, holdMs: Long = 8_000): Double? {
    var best: Double? = null
    var from = 0
    for (to in heart.indices) {
        while (heart[to].timeMs - heart[from].timeMs > holdMs) from++
        if (to - from < 2) continue
        val held = (from..to).minOf { heart[it].value }
        if (held > (best ?: 0.0)) best = held
    }
    return best ?: heart.maxOfOrNull { it.value }
}

/** What happened to the height in a pause wasn't climbed: a lift, or another place. */
private fun climbed(altitudes: List<Pair<Long, Double>>, pauses: List<LongRange>): Double =
    altitudes
        .groupBy { (time, _) -> pauses.count { it.last <= time } }
        .values
        .sumOf { part -> climb(part.map { it.second }).first }

/**
 * Kilocalories per minute from heart rate (Keytel 2005). Not made for rest, so never below zero.
 */
fun energyPerMinute(heartRate: Double, weightKg: Double, age: Int, sex: Sex?): Double {
    val male = -55.0969 + 0.6309 * heartRate + 0.1988 * weightKg + 0.2017 * age
    val female = -20.4022 + 0.4472 * heartRate - 0.1263 * weightKg + 0.074 * age
    val joule =
        when (sex) {
            Sex.MALE -> male
            Sex.FEMALE -> female
            null -> (male + female) / 2
        }
    return (joule / 4.184).coerceAtLeast(0.0)
}

private fun smooth(values: List<Pair<Long, Double>>, windowMs: Long): List<Pair<Long, Double>> {
    var from = 0
    var to = 0
    var sum = 0.0
    return values.map { (time, _) ->
        while (to < values.size && values[to].first <= time + windowMs / 2) sum +=
            values[to++].second
        while (values[from].first < time - windowMs / 2) sum -= values[from++].second
        time to sum / (to - from)
    }
}

/** Kilometre by kilometre, the last one as long as it is. */
fun splits(
    track: List<CorrectedPoint>,
    heart: List<Sample>,
    pauses: List<LongRange> = emptyList(),
    length: Double = 1000.0,
): List<Split> {
    if (track.size < 2) return emptyList()
    val result = mutableListOf<Split>()
    fun add(from: Double, to: Double, distance: Double) {
        val paused =
            pauses
                .filter { it.first >= from - 1000 && it.last <= to + 1000 }
                .sumOf { it.last - it.first }
        val beats = heart.filter { it.timeMs >= from && it.timeMs < to }.map { it.value }
        result +=
            Split(
                result.size + 1,
                distance,
                (to - from).toLong() - paused,
                if (beats.isEmpty()) null else beats.average().roundToInt(),
            )
    }
    var start = track.first().timeMs.toDouble()
    var next = length
    track.zipWithNext { a, b ->
        while (b.distance >= next) {
            val part =
                if (b.distance > a.distance) (next - a.distance) / (b.distance - a.distance)
                else 1.0
            val at = a.timeMs + part * (b.timeMs - a.timeMs)
            add(start, at, length)
            start = at
            next += length
        }
    }
    val rest = track.last().distance - (next - length)
    if (rest > 50) add(start, track.last().timeMs.toDouble(), rest)
    return result
}

/** The value at [time] between its neighbours, or null when they are too far apart. */
private fun at(values: List<Pair<Long, Double>>, time: Long, reachMs: Long): Double? {
    if (values.isEmpty()) return null
    val i = values.binarySearchBy(time) { it.first }
    if (i >= 0) return values[i].second
    val after = values.getOrNull(-i - 1)
    val before = values.getOrNull(-i - 2)
    if (before == null || after == null)
        return (before ?: after)?.takeIf { abs(it.first - time) <= reachMs }?.second
    if (after.first - before.first > 2 * reachMs) return null
    val part = (time - before.first).toDouble() / (after.first - before.first)
    return before.second + part * (after.second - before.second)
}

private fun moments(
    duration: Long,
    track: List<CorrectedPoint>,
    heart: List<Sample>,
    altitudes: List<Pair<Long, Double>>,
    cadences: List<Pair<Long, Double>>,
    contacts: List<Pair<Long, Double>>,
    bounces: List<Pair<Long, Double>>,
    count: Int = 240,
): List<Moment> {
    if (duration <= 0) return emptyList()
    val step = maxOf(1000L, duration / count)
    val distances = track.map { it.timeMs to it.distance }
    val speeds = smooth(track.map { it.timeMs to it.speed }, maxOf(20_000, step))
    val beats = smooth(heart.map { it.timeMs to it.value }, maxOf(5_000, step))
    val window = maxOf(30_000, 3 * step)
    val strides = smooth(cadences, window)
    val ground = smooth(contacts, window)
    val up = smooth(bounces, window)
    var last = 0.0
    return (0..duration step step).map { time ->
        last = at(distances, time, 60_000) ?: last
        val speed = at(speeds, time, 15_000)
        val cadence = at(strides, time, 45_000)
        Moment(
            time,
            last,
            speed,
            at(beats, time, 15_000),
            at(altitudes, time, 30_000),
            cadence,
            if (speed == null || cadence == null) null else stepLength(speed, cadence),
            at(ground, time, 30_000),
            at(up, time, 30_000),
        )
    }
}
