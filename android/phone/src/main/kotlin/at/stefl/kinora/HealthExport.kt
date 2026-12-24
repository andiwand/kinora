package at.stefl.kinora

import android.util.Log
import at.stefl.kinora.core.Archive
import at.stefl.kinora.core.Exercise
import at.stefl.kinora.core.ExerciseSamples
import at.stefl.kinora.core.MinuteCounts
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.PhaseSpan
import at.stefl.kinora.core.SampleTaker
import at.stefl.kinora.core.Slept
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Stream
import at.stefl.kinora.core.exerciseOf
import at.stefl.kinora.core.night
import at.stefl.kinora.core.readCsv
import at.stefl.kinora.core.readSamples
import at.stefl.kinora.core.skyOf
import at.stefl.kinora.core.sleepOf
import at.stefl.kinora.core.stageOf
import at.stefl.kinora.core.timeOf
import at.stefl.kinora.shared.BodyKind
import at.stefl.kinora.shared.BodyRow
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.MinuteRow
import at.stefl.kinora.shared.SurroundingsRow
import at.stefl.kinora.shared.toRow
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Takes in what Google Health put into a Google Takeout, see "Google Takeout" in spec/data.md. A
 * Takeout can come in several archives; they are read as one. Doing it twice changes nothing.
 */
class HealthExport(
    private val library: Library,
    archives: List<Archive>,
    private val onWorkout: () -> Unit,
) {
    private class Place(val archive: Archive, val entry: Archive.Entry)

    /** The names of the files are English in every language, those of the folders are not. */
    private val files: Map<String, Place> =
        archives
            .flatMap { archive -> archive.entries.map { Place(archive, it) } }
            .filter { it.entry.file.endsWith(".csv") }
            .groupBy { it.entry.file.lowercase() }
            // The same file in two exports: the larger one goes on for longer.
            .mapValues { (_, all) -> all.maxBy { it.entry.packed } }
    private val zone = ZoneId.systemDefault()
    private val store = library.store

    /** Files that are damaged. */
    var failed = 0
        private set

    suspend fun take() {
        if (files.isEmpty()) return
        val profile = library.profile()
        body()
        surroundings()
        // The load and the energy of what is here already depend on weight and resting heart rate.
        if (library.profile() != profile) library.recalculateAll()
        val exercises = mutableMapOf<String, Pair<Exercise, String>>()
        rows("userexercises") { row ->
            exerciseOf(row)?.let { exercises[it.id] = it to row["utc_offset"].orEmpty() }
        }
        days(exercises.values.sortedBy { it.first.start })
        nights()
        strain()
    }

    private fun named(name: String): List<Place> {
        val pattern = Regex("${Regex.escape(name)}(_\\d{4}-\\d{2}-\\d{2})?\\.csv")
        return files.filterKeys(pattern::matches).toSortedMap().values.toList()
    }

    /** The files that begin with a day, by that day. */
    private fun dated(name: String): Map<LocalDate, Place> {
        val pattern = Regex("${Regex.escape(name)}_(\\d{4})-(\\d{2})-(\\d{2})\\.csv")
        return files.entries
            .mapNotNull { (file, place) ->
                val (year, month, day) =
                    pattern.matchEntire(file)?.destructured ?: return@mapNotNull null
                if (month.toInt() !in 1..12 || day.toInt() !in 1..31) return@mapNotNull null
                val first = LocalDate.of(year.toInt(), month.toInt(), 1)
                first.plusDays(day.toLong() - 1) to place
            }
            .toMap()
    }

    private fun read(place: Place?, block: (InputStream) -> Unit) {
        if (place == null) return
        try {
            place.archive.open(place.entry).use(block)
        } catch (e: IOException) {
            // The rest of this file is damaged. What was read stays.
            Log.w("Kinora", "import ${place.entry.file}", e)
            failed++
        }
    }

    private fun rows(name: String, row: (Map<String, String>) -> Unit) =
        named(name).forEach { place -> read(place) { readCsv(it, row) } }

    // Body

    private suspend fun body() {
        suspend fun put(kind: BodyKind, values: Map<Long, Double>) {
            if (values.isEmpty()) return
            // What came straight from a device is better than what went through a service.
            val known =
                store
                    .bodyBetween(kind.name, values.keys.min(), values.keys.max() + 1)
                    .filter { it.origin != ORIGIN }
                    .map { it.time }
                    .toSet()
            values
                .filterKeys { it !in known }
                .map { (time, value) -> BodyRow(kind.name, time, value, ORIGIN) }
                .chunked(500)
                .forEach { store.putBody(it) }
        }
        suspend fun take(
            name: String,
            kind: BodyKind,
            daily: Boolean = true,
            believable: ClosedRange<Double>,
            factor: Double = 1.0,
        ) {
            val values = mutableMapOf<Long, Double>()
            for (place in named(name)) read(place) { input ->
                readSamples(input, 1) { time, v, _ ->
                    val value = v[0] * factor
                    // A daily value has the midnight of a day in no time zone.
                    val at = if (daily) startOf(LocalDate.ofEpochDay(time / DAY_MS)) else time
                    if (value in believable) values[at] = value
                }
            }
            put(kind, values)
        }
        take("weight", BodyKind.WEIGHT, false, 20.0..350.0, 0.001)
        take("body_fat", BodyKind.BODY_FAT, false, 1.0..80.0)
        take("daily_resting_heart_rate", BodyKind.RESTING_HEART_RATE, true, 25.0..150.0)
        take("daily_heart_rate_variability", BodyKind.VARIABILITY, true, 1.0..400.0)
        take("daily_respiratory_rate", BodyKind.BREATHING, true, 4.0..60.0)
        take("daily_oxygen_saturation", BodyKind.OXYGEN, true, 50.0..100.0)
        take(
            "daily_sleep_temperature_derivations",
            BodyKind.SKIN_TEMPERATURE,
            true,
            20.0..43.0,
        )

        val stress = mutableMapOf<Long, Double>()
        rows("body_response_event") { row ->
            val time = timeOf(row["timestamp"])
            val seconds = Regex("\\d+").find(row["Duration"].orEmpty())?.value?.toDoubleOrNull()
            if (time != null && seconds != null) stress[time] = seconds / 60
        }
        put(BodyKind.STRESS, stress)
    }

    private fun startOf(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()

    private suspend fun surroundings() {
        val all = mutableMapOf<Long, SurroundingsRow>()
        rows("weather_forecast") { row ->
            val time = timeOf(row["timestamp"]) ?: return@rows
            val sky = skyOf(row) ?: return@rows
            all[time] =
                SurroundingsRow(
                    time,
                    sky.celsius,
                    sky.feelsLike,
                    sky.humidity,
                    sky.wind,
                    sky.code,
                    origin = ORIGIN,
                )
        }
        rows("coarse_physical_location") { row ->
            val time = timeOf(row["timestamp"]) ?: return@rows
            val place =
                listOf("locality name", "administrative area name", "country name")
                    .firstNotNullOfOrNull { row[it]?.takeIf(String::isNotBlank) } ?: return@rows
            all[time] = (all[time] ?: SurroundingsRow(time, origin = ORIGIN)).copy(place = place)
        }
        all.values.chunked(500).forEach { store.putSurroundings(it) }
    }

    // Minutes and workouts

    /** Goes through all days once, month by month: a day of heart rate has forty thousand lines. */
    private suspend fun days(exercises: List<Pair<Exercise, String>>) {
        val counted = listOf("steps", "distance", "floors", "calories").map { dated(it) }
        val heart = dated("heart_rate")
        val gps = dated("gps_location")
        val pace = dated("live_pace")
        val contact = dated("ground_contact_time")
        val bounce = dated("vertical_oscillation")
        fun dayOf(time: Long) = LocalDate.ofEpochDay(Math.floorDiv(time, DAY_MS))
        val months =
            (counted.flatMap { it.keys } +
                    heart.keys +
                    exercises.flatMap { listOf(dayOf(it.first.start), dayOf(it.first.stop)) })
                .map { YearMonth.from(it) }
                .toSortedSet()
        val open = mutableMapOf<String, ExerciseSamples>()
        for (month in months) {
            val from = month.atDay(1).toEpochDay() * DAY_MINUTES
            val size = month.lengthOfMonth() * DAY_MINUTES
            val (steps, metres, floors, energy) =
                counted.map { files ->
                    val counts = MinuteCounts(size)
                    for ((day, place) in files) if (YearMonth.from(day) == month)
                        read(place) { input ->
                            readSamples(input, 1) { time, v, source ->
                                counts.add((time / 60_000 - from).toInt(), v[0], source)
                            }
                        }
                    counts.best()
                }
            val beats = FloatArray(size)
            val count = IntArray(size)
            for (date in 1..month.lengthOfMonth()) {
                val day = month.atDay(date)
                val now = exercises.filter { (it, _) ->
                    dayOf(it.start) <= day && dayOf(it.stop) >= day
                }
                for ((exercise, _) in now) open.getOrPut(exercise.id) { ExerciseSamples(exercise) }
                val running = open.values.toList()
                read(heart[day]) { input ->
                    readSamples(input, 1) { time, v, _ ->
                        val minute = (time / 60_000 - from).toInt()
                        if (minute in 0 until size && v[0] > 0) {
                            beats[minute] += v[0].toFloat()
                            count[minute]++
                        }
                        for (one in running) one.sample(Stream.HEART_RATE, time, v[0])
                    }
                }
                if (running.isEmpty()) continue
                fun each(files: Map<LocalDate, Place>, columns: Int, taker: SampleTaker) =
                    read(files[day]) { readSamples(it, columns, taker) }
                each(gps, 3) { time, v, _ -> running.forEach { it.point(time, v[0], v[1], v[2]) } }
                each(pace, 3) { time, v, source ->
                    running.forEach { it.pace(time, v[0], v[1] / 1000, source) }
                }
                each(contact, 1) { time, v, _ ->
                    running.forEach { it.sample(Stream.CONTACT, time, v[0]) }
                }
                each(bounce, 1) { time, v, _ ->
                    running.forEach { it.sample(Stream.BOUNCE, time, v[0] / 100) }
                }
                for ((exercise, offset) in now) if (dayOf(exercise.stop) == day) {
                    val samples = open.remove(exercise.id) ?: continue
                    val zone = if (OFFSET.matches(offset)) offset else "Z"
                    val exchanged =
                        samples.finish(
                            zone,
                            { metres.getOrNull((it - from).toInt())?.toDouble() ?: 0.0 },
                        ) {
                            steps.getOrNull((it - from).toInt())?.toDouble() ?: 0.0
                        }
                    if (library.import(exchanged.recording, exchanged.metres) != null) onWorkout()
                }
            }
            val rows =
                (0 until size).mapNotNull { i ->
                    if (steps[i] + metres[i] + floors[i] + energy[i] <= 0 && count[i] == 0)
                        return@mapNotNull null
                    MinuteRow(
                        from + i,
                        Source.IMPORT.key.toString(),
                        Math.round(steps[i]),
                        floors[i].toDouble(),
                        metres[i].toDouble(),
                        energy[i].toDouble(),
                        if (count[i] == 0) null else Math.round(beats[i] / count[i]),
                    )
                }
            rows.chunked(5000).forEach { library.putMinutes(it) }
        }
    }

    // Nights

    private suspend fun nights() {
        val all = mutableMapOf<String, Slept>()
        rows("usersleeps") { row -> sleepOf(row)?.let { all[it.id] = it } }
        val stages = mutableMapOf<String, MutableSet<PhaseSpan>>()
        rows("usersleepstages") { row ->
            stageOf(row)?.let { (id, span) -> stages.getOrPut(id) { mutableSetOf() } += span }
        }
        val days =
            all.values.groupBy {
                Instant.ofEpochMilli(it.stop).atZone(zone).toLocalDate().toEpochDay()
            }
        for ((day, sleeps) in days) {
            val longest = sleeps.maxBy { it.stop - it.start }
            val known = store.night(day)
            // As with Health Connect: times the user corrected stay.
            if (known?.source == "u") continue
            val phases = stages[longest.id].orEmpty().sortedBy { it.from }
            val hasPhases = phases.any { it.phase != Phase.AWAKE }
            if (!hasPhases && known != null) continue
            val from = longest.start / 60_000
            val to = longest.stop / 60_000
            val minutes = store.minutes(from, to).map { it.toMinute() }
            store.putNight(
                if (hasPhases) {
                    val lowest = minutes.mapNotNull { it.heartRate }.minOrNull()
                    Night(from, to, phases, lowest ?: known?.lowestHeartRate).toRow(day, "i")
                } else
                // Google only said when. The rest is our own estimate, as for a night of the watch.
                night(from, to, minutes, phases.map { it.from..it.to }).toRow(day, "w")
            )
        }
    }

    private suspend fun strain() {
        val first = store.firstMinute() ?: return
        var day = Instant.ofEpochSecond(first * 60).atZone(zone).toLocalDate()
        while (!day.isAfter(LocalDate.now(zone))) {
            library.strain(day)
            day = day.plusDays(1)
        }
    }

    private companion object {
        const val ORIGIN = "google"
        const val DAY_MINUTES = 24 * 60
        const val DAY_MS = DAY_MINUTES * 60_000L
        val OFFSET = Regex("[+-]\\d{2}:\\d{2}")
    }
}
