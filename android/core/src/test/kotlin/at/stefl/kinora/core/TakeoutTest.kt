package at.stefl.kinora.core

import java.nio.file.Files
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeoutTest {
    private fun rows(text: String) = buildList { readCsv(text.byteInputStream()) { add(it) } }

    private fun at(time: String) = Instant.parse(time).toEpochMilli()

    @Test
    fun anArchiveIsReadInAnyOrder() {
        val file = Files.createTempFile("takeout", ".zip")
        try {
            val large = ByteArray(300_000) { (it * 7 % 251).toByte() }
            ZipOutputStream(Files.newOutputStream(file)).use { zip ->
                for ((name, bytes) in
                    listOf("Übung/a.csv" to "first".toByteArray(), "b/large" to large)) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                zip.setComment("a comment at the end")
            }
            Files.newByteChannel(file).use { channel ->
                val archive = Archive.open(channel)!!
                assertEquals(listOf("Übung/a.csv", "b/large"), archive.entries.map { it.name })
                assertArrayEquals(large, archive.open(archive.entries[1]).use { it.readBytes() })
                assertEquals("a.csv", archive.entries[0].file)
                assertEquals(
                    "first",
                    archive.open(archive.entries[0]).use { String(it.readBytes()) },
                )
            }
            Files.write(file, "This is no archive, but a text.".toByteArray())
            Files.newByteChannel(file).use { assertNull(Archive.open(it)) }
            Files.write(file, ByteArray(0))
            Files.newByteChannel(file).use { assertNull(Archive.open(it)) }
        } finally {
            Files.delete(file)
        }
    }

    @Test
    fun csvWithQuotes() {
        val read = rows("a,b,c\r\n1,\"x, \"\"y\"\"\nz\",3\r\n\n4,,6")
        assertEquals(2, read.size)
        assertEquals("x, \"y\"\nz", read[0]["b"])
        assertEquals("", read[1]["b"])
        assertEquals("6", read[1]["c"])
    }

    @Test
    fun samplesOfAllKinds() {
        val got = mutableListOf<String>()
        val text =
            "timestamp,latitude,longitude,data source\n" +
                "2026-02-28T23:59:59Z,48.123456,-16.5,Watch\n" +
                "2026-03-01T00:00:00.250Z,,1e2,Watch\r\n" +
                "broken\n2026-13-01T00:00:00Z,1,2,Watch\n" +
                "2026-03-01T00:00:01Z,95.12345678901234567890,7,Phone"
        readSamples(text.byteInputStream(), 2) { time, v, source ->
            got += "$time ${v[0]} ${v[1]} $source"
        }
        assertEquals(
            listOf(
                "${at("2026-02-28T23:59:59Z")} 48.123456 -16.5 Watch",
                "${at("2026-03-01T00:00:00.250Z")} NaN 100.0 Watch",
                "${at("2026-03-01T00:00:01Z")} ${95.12345678901234567890} 7.0 Phone",
            ),
            got,
        )
    }

    @Test
    fun phoneAndWatchAreNeverAddedUp() {
        val counts = MinuteCounts(30)
        for (m in 0 until 15) counts.add(m, 100.0, "watch")
        for (m in 0 until 20) counts.add(m, 60.0, "phone")
        counts.add(99, 5.0, "phone")
        assertEquals(15 * 100.0 + 5 * 60.0, counts.best().sum().toDouble(), 0.0)
        assertEquals(0.0, MinuteCounts(3).best().sum().toDouble(), 0.0)
    }

    @Test
    fun workoutsAndTheirSport() {
        val run =
            rows(
                    "exercise_id,exercise_start,exercise_end,activity_name,tracker_total_distance_mm\n" +
                        "42,2026-08-01T06:00:00Z,2026-08-01T06:30:00Z,Structured Workout,6000000"
                )
                .single()
        val start = at("2026-08-01T06:00:00Z")
        assertEquals(
            Exercise("42", "Structured Workout", start, start + 1_800_000, 6000.0),
            exerciseOf(run),
        )
        assertNull(exerciseOf(run + ("deletion_reason" to "USER")))
        assertNull(exerciseOf(run + ("exercise_id" to "../42")))
        assertEquals(Sport.RUN, sportOf("Structured Workout", 165.0, 3.0))
        assertEquals(Sport.RUN, sportOf("Structured Workout", null, 3.0))
        assertEquals(Sport.WALK, sportOf("Structured Workout", 105.0, 1.4))
        assertEquals(Sport.OTHER, sportOf("Structured Workout", null, null))
        assertEquals(Sport.RIDE, sportOf("Outdoor Bike", null, null))
        assertEquals(Sport.OTHER, sportOf("Swim", null, 0.5))
    }

    @Test
    fun aWorkoutIsPutTogetherFromItsSamples() {
        val exercise = Exercise("7", "Structured Workout", 600_000, 1_800_000, null)
        val samples = ExerciseSamples(exercise)
        samples.sample(Stream.HEART_RATE, 599_999, 90.0)
        samples.sample(Stream.HEART_RATE, 600_000, 100.0)
        samples.point(610_000, 48.0, 16.0, Double.NaN)
        samples.point(611_000, Double.NaN, 16.0, 200.0)
        for (i in 0 until 1200) {
            samples.pace(600_000L + i * 1000, 2.8, 3.0, "watch")
            samples.pace(600_000L + i * 1000, 2.8, 3.0, "phone")
        }
        val (recording, metres) = samples.finish { 0.0 }
        assertEquals("google-7", recording.info.id)
        assertEquals(Sport.RUN, recording.info.sport)
        assertEquals(1_200_000, recording.durationMs)
        assertEquals(3600.0, metres!!, 0.01)
        assertEquals(1, recording.streams.getValue(Stream.HEART_RATE).size)
        assertEquals(TrackPoint(10_000, 48.0, 16.0, null, null), recording.track.single())
        assertEquals(3360.0, recording.streams.getValue(Stream.STEPS).last().value, 0.01)

        // Only the steps of the day are known.
        val walk = ExerciseSamples(exercise.copy(name = "Outdoor Walk")).finish { 100.0 }
        assertEquals(Sport.WALK, walk.recording.info.sport)
        assertEquals(2000.0, walk.recording.streams.getValue(Stream.STEPS).last().value, 0.0)
        assertNull(walk.metres)
        val measured =
            ExerciseSamples(exercise.copy(name = "Outdoor Walk")).finish("Z", { 75.0 }) { 100.0 }
        assertEquals(1500.0, measured.metres!!, 0.0)
        val ride = ExerciseSamples(exercise.copy(name = "Bike")).finish { 100.0 }
        assertTrue(ride.recording.streams.isEmpty())
    }

    @Test
    fun twoServicesDoNotDoubleTheSteps() {
        fun of(id: String) =
            ExerciseSamples(Exercise(id, "Run", 0, 1_200_000, 3000.0)).finish { 160.0 }.recording
        val both = merge(listOf(of("1"), of("2")))
        assertEquals(3200.0, both.streams.getValue(Stream.STEPS).maxOf { it.value }, 0.0)
    }

    @Test
    fun nightsKeepTheirPhases() {
        val stage =
            rows(
                "sleep_id,sleep_stage_type,sleep_stage_start,sleep_stage_end\n" +
                    "7,REM,2026-08-01T01:00:00Z,2026-08-01T01:20:30Z\n" +
                    "7,UNSPECIFIED,2026-08-01T01:20:30Z,2026-08-01T01:30:00Z"
            )
        val start = at("2026-08-01T01:00:00Z") / 60_000
        assertEquals("7" to PhaseSpan(start, start + 21, Phase.DREAM), stageOf(stage[0]))
        assertNull(stageOf(stage[1]))
    }

    @Test
    fun rainOnlyWhenItProbablyRained() {
        fun sky(kind: String, chance: Int, clouds: Int): SkyKind? {
            val name = "current weather conditions"
            val row =
                mapOf(
                    "$name temperature celsius" to "3.9",
                    "$name precipitation type" to kind,
                    "$name precipitation chance percent" to "$chance",
                    "$name cloud cover percent" to "$clouds",
                )
            return kindOf(skyOf(row)!!.code!!)
        }
        assertEquals(SkyKind.CLEAR, sky("RAIN", 5, 3))
        assertEquals(SkyKind.CLOUDY, sky("RAIN", 5, 94))
        assertEquals(SkyKind.RAIN, sky("RAIN", 88, 100))
        assertEquals(SkyKind.SLEET, sky("RAIN_AND_SNOW", 60, 100))
        assertEquals(SkyKind.SNOW, sky("SNOW", 60, 100))
        assertTrue(skyOf(emptyMap()) == null)
    }
}
