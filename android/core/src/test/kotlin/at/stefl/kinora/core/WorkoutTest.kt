package at.stefl.kinora.core

import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val METRE = 1 / 111_195.08

class WorkoutTest {
    private val profile = Profile(Sex.MALE, 1990, 180.0, 75.0, 190, 50)

    /** Straight to the north at [speed], one point a second, with the noise of a real receiver. */
    private fun line(
        seconds: Int,
        speed: Double,
        noise: Double = 0.0,
        from: Int = 0,
        seed: Long = 1,
    ): List<TrackPoint> {
        val random = Random(seed)
        var driftX = 0.0
        var driftY = 0.0
        return (0..seconds).map { s ->
            driftX = 0.9 * driftX + noise * random.nextGaussian() * 0.44
            driftY = 0.9 * driftY + noise * random.nextGaussian() * 0.44
            TrackPoint(
                (from + s) * 1000L,
                48.0 + (s * speed + driftY) * METRE,
                16.0 + driftX * METRE / cos(Math.toRadians(48.0)),
                200.0,
                maxOf(3.0, noise),
            )
        }
    }

    @Test
    fun aCleanTrackKeepsItsLength() {
        val track = correctTrack(line(600, 3.0), Sport.RUN)
        assertEquals(1800.0, track.last().distance, 10.0)
        assertEquals(3.0, track[300].speed, 0.05)
    }

    @Test
    fun noiseIsRemoved() {
        val noisy = line(1200, 3.0, noise = 4.0)
        val raw = rawLength(noisy)
        val corrected = correctTrack(noisy, Sport.RUN).last().distance
        assertTrue("raw $raw", raw > 3800)
        assertEquals(3600.0, corrected, 3600 * 0.015)
    }

    @Test
    fun standingStillIsNoDistance() {
        val corrected = correctTrack(line(900, 0.0, noise = 4.0), Sport.WALK)
        assertTrue("${corrected.last().distance}", corrected.last().distance < 60)
    }

    @Test
    fun aJumpIsThrownOut() {
        val track = line(300, 3.0).toMutableList()
        track[150] = track[150].copy(latitude = track[150].latitude + 500 * METRE)
        assertEquals(900.0, correctTrack(track, Sport.RUN).last().distance, 10.0)
    }

    @Test
    fun aSecondReceiverMakesItBetter() {
        fun error(points: List<TrackPoint>) =
            correctTrack(points, Sport.RUN).map { abs(it.longitude - 16.0) / METRE }.average()
        val one = line(900, 3.0, noise = 5.0, seed = 3)
        val other = line(900, 3.0, noise = 5.0, seed = 4)
        assertTrue(error(one + other) < error(one))
    }

    @Test
    fun aTunnelCountsAndAPauseDoesNot() {
        val before = line(100, 3.0)
        val after = line(100, 3.0, from = 200).map { it.copy(latitude = it.latitude + 600 * METRE) }
        val tunnel = correctTrack(before + after, Sport.RUN)
        assertEquals(900.0, tunnel.last().distance, 10.0)
        assertEquals(1, tunnel.count { it.afterGap })
        val paused = correctTrack(before + after, Sport.RUN, listOf(100_000L..200_000L))
        assertEquals(600.0, paused.last().distance, 10.0)
    }

    private fun run(): Recording {
        val heart = (0..1800).map { Sample(it * 1000L, 150.0, Source.STRAP) }
        val watch = (0..1800).map { Sample(it * 1000L, 90.0, Source.WATCH) }
        return Recording(
            RecordingInfo("r", Source.WATCH, Sport.RUN, 0, "Z"),
            line(1800, 3.0),
            mapOf(Stream.HEART_RATE to heart + watch),
            listOf(Mark(1_800_000, MarkType.END)),
        )
    }

    @Test
    fun aWholeRun() {
        val result = analyse(run(), profile, 2026)
        assertEquals(5400.0, result.distance, 20.0)
        assertEquals(150, result.averageHeartRate)
        assertEquals(Source.STRAP, result.heartRateSource)
        assertEquals(6, result.splits.size)
        assertEquals(333.3, result.splits[1].pace, 1.5)
        assertEquals(1_800_000.0, result.movingMs.toDouble(), 5000.0)
        // 150 of 190 is 79 %: the third zone.
        assertEquals(1_800_000, result.zonesMs[2])
        assertEquals(0.0, result.climbed!!, 0.0)
        assertEquals(400.0, result.energy!!, 100.0)
        assertTrue(result.load!! in 40.0..90.0)
    }

    @Test
    fun anEmptyRecordingHasNoValues() {
        val result =
            analyse(Recording(RecordingInfo("e", Source.PHONE, Sport.RUN, 0, "Z")), Profile(), 2026)
        assertEquals(0.0, result.distance, 0.0)
        assertNull(result.averageHeartRate)
        assertNull(result.energy)
        assertNull(result.load)
        assertTrue(result.splits.isEmpty())
    }

    @Test
    fun aWorseSourceOnlyFillsGaps() {
        val strap = (0..60).filter { it !in 20..40 }.map { Sample(it * 1000L, 150.0, Source.STRAP) }
        val watch = (0..60).map { Sample(it * 1000L, 100.0, Source.WATCH) }
        val chosen = chooseHeartRate(strap + watch)
        assertTrue(chosen.filter { it.timeMs < 15_000 }.all { it.source == Source.STRAP })
        assertEquals(Source.WATCH, chosen.single { it.timeMs == 30_000L }.source)
    }

    @Test
    fun climbingIgnoresWobbles() {
        val stairs = (0..100).map { it + if (it % 2 == 0) 1.0 else -1.0 }
        assertEquals(100.0, climb(stairs).first, 5.0)
        assertEquals(0.0, climb((0..100).map { it % 2 * 2.0 }).first, 0.0)
    }

    @Test
    fun vo2maxOfASteadyRun() {
        // 3 m/s cost 36 ml/kg/min above rest; 150 is 71 % of the reserve from 50 to 190.
        assertEquals(53.9, vo2maxOf(3.0, 0.0, 150.0, 50, 190)!!, 0.1)
        assertEquals(53.9, vo2maxOf(analyse(run(), profile, 2026), Sport.RUN, 50, 190)!!, 0.6)
        assertNull(vo2maxOf(3.0, 0.0, 80.0, 50, 190))
        assertNull(vo2maxOf(analyse(run(), profile, 2026), Sport.RIDE, 50, 190))
    }

    @Test
    fun raceTimesMatchTheTables() {
        // Daniels' table: VDOT 50 runs 5 km in 19:57 and 10 km in 41:21.
        assertEquals(1197.0, raceTime(50.0, 5000.0), 4.0)
        assertEquals(2481.0, raceTime(50.0, 10_000.0), 6.0)
    }

    @Test
    fun fitnessGrowsSlowerThanFatigue() {
        val form = form(List(14) { 80.0 } + List(14) { 0.0 })
        assertTrue(form[13].balance < 0)
        assertTrue(form.last().balance > 0)
    }

    @Test
    fun usualNeedsTwoWeeks() {
        val before = List(20) { 50.0 + it % 3 }
        assertEquals(Usual.UNKNOWN, usual(60.0, before.take(10)))
        assertEquals(Usual.USUAL, usual(51.0, before))
        assertEquals(Usual.ABOVE, usual(60.0, before))
        assertEquals(Usual.BELOW, usual(44.0, before))
    }

    @Test
    fun bestKilometre() {
        val slow = line(400, 2.5)
        val fast =
            line(300, 4.0, from = 401).map { it.copy(latitude = it.latitude + 1002.5 * METRE) }
        val track = correctTrack(slow + fast, Sport.RUN)
        assertEquals(250_000.0, bestEffort(track, 1000.0)!!.toDouble(), 4000.0)
        assertNull(bestEffort(track, 5000.0))
    }

    @Test
    fun gpxGoesOutAndComesBack() {
        val recording = run()
        val gpx = writeGpx("Up & <down>", recording.info, analyse(recording, profile, 2026))
        val read = readExchange(gpx.byteInputStream())!!.recording
        assertEquals(Sport.RUN, read.info.sport)
        assertEquals(recording.track.size, read.track.size)
        assertEquals(150.0, read.streams[Stream.HEART_RATE]!!.first().value, 0.0)
        assertEquals(read.info.id, readExchange(gpx.byteInputStream())!!.recording.info.id)
    }

    @Test
    fun tcxFromTakeout() {
        val tcx =
            """<?xml version="1.0"?><TrainingCenterDatabase><Activities><Activity Sport="Running"><Lap>
            <Track><Trackpoint><Time>2026-05-21T07:02:00Z</Time><Position><LatitudeDegrees>48.1</LatitudeDegrees>
            <LongitudeDegrees>16.2</LongitudeDegrees></Position><AltitudeMeters>210</AltitudeMeters>
            <HeartRateBpm><Value>121</Value></HeartRateBpm></Trackpoint><Trackpoint><Time>2026-05-21T07:02:05.500Z</Time>
            </Trackpoint></Track></Lap></Activity></Activities></TrainingCenterDatabase>"""
        val read = readExchange(tcx.byteInputStream())!!.recording
        assertEquals(Sport.RUN, read.info.sport)
        assertEquals(TrackPoint(0, 48.1, 16.2, 210.0), read.track.single())
        assertEquals(5500, read.durationMs)
        assertNull(readExchange("not xml".byteInputStream()))
        assertNull(readExchange("<gpx/>".byteInputStream()))
    }

    private fun lap(sport: String, from: String, to: String, seconds: Int, metres: Int) =
        """<Activity Sport="$sport"><Lap><TotalTimeSeconds>$seconds</TotalTimeSeconds>
        <DistanceMeters>$metres</DistanceMeters><Track>
        <Trackpoint><Time>2026-05-21T$from:00Z</Time><DistanceMeters>0</DistanceMeters></Trackpoint>
        <Trackpoint><Time>2026-05-21T$to:00Z</Time><DistanceMeters>9</DistanceMeters></Trackpoint>
        </Track></Lap></Activity>"""

    private fun tcxOf(vararg laps: String) =
        readExchange(
            "<TrainingCenterDatabase><Activities>${laps.joinToString("")}</Activities></TrainingCenterDatabase>"
                .byteInputStream()
        )!!

    @Test
    fun aFileWithoutARouteStatesItsDistance() {
        val run =
            tcxOf(
                lap("Walking", "07:00", "07:05", 300, 400),
                lap("Running", "07:05", "07:35", 1800, 6000),
                lap("Walking", "07:35", "07:40", 300, 350),
            )
        assertEquals(Sport.RUN, run.recording.info.sport)
        assertEquals(6750.0, run.metres!!, 0.0)
        assertFalse(hasWholeRoute(run.recording))
        // A ride of 300 m in half an hour comes from the step counter.
        assertNull(tcxOf(lap("Biking", "07:00", "07:30", 1800, 300)).metres)
        assertEquals(9000.0, tcxOf(lap("Biking", "07:00", "07:30", 1800, 9000)).metres!!, 0.0)
    }

    @Test
    fun aFewPointsAreNoRoute() {
        fun walk(vararg minutes: Int) =
            Recording(
                RecordingInfo("w", Source.IMPORT, Sport.WALK, 0, "Z"),
                minutes.map { TrackPoint(it * 60_000L, 48.0 + it / 1000.0, 16.0) },
                marks = listOf(Mark(30 * 60_000L, MarkType.END)),
            )
        assertTrue(hasWholeRoute(walk(*(0..30).toList().toIntArray())))
        assertTrue(hasWholeRoute(walk(*(5..30).toList().toIntArray())))
        assertFalse(hasWholeRoute(walk(0, 1, 2, 14, 15, 30)))
        assertFalse(hasWholeRoute(walk(12)))
    }

    private fun part(id: String, source: Source, minute: Int, minutes: Int, hectopascal: Double) =
        Recording(
            RecordingInfo(id, source, Sport.RUN, minute * 60_000L, "Z"),
            emptyList(),
            mapOf(
                Stream.STEPS to (0..minutes).map { Sample(it * 60_000L, it * 160.0, source) },
                Stream.PRESSURE to
                    (0..minutes * 60).map { Sample(it * 1000L, hectopascal, source) },
            ),
            listOf(Mark(minutes * 60_000L, MarkType.END)),
        )

    @Test
    fun aWatchThatStartedAgainCountsOn() {
        val merged =
            merge(
                listOf(
                    part("b", Source.WATCH, 27, 33, 1000.0),
                    part("p", Source.PHONE, 0, 60, 1001.0),
                    part("a", Source.WATCH, 1, 24, 1000.0),
                )
            )
        val result = analyse(merged, profile, 2026)
        assertEquals((24 + 33) * 160, result.steps)
        assertEquals(60 * 60_000L, result.durationMs)
        // Two barometers never agree, and that is no climb.
        assertEquals(0.0, result.climbed!!, 0.01)
    }

    @Test
    fun gpxInventsNoHeartRate() {
        val heart = (0..200).map { Sample(it * 1000L, 150.0, Source.STRAP) }
        val recording =
            Recording(
                RecordingInfo("x", Source.PHONE, Sport.RUN, 0, "Z"),
                line(900, 3.0),
                mapOf(Stream.HEART_RATE to heart),
                listOf(Mark(900_000, MarkType.END)),
            )
        val gpx = writeGpx("x", recording.info, analyse(recording, profile, 2026))
        val beats = Regex("<gpxtpx:hr>").findAll(gpx).count()
        assertTrue("$beats", beats in 195..235)
    }

    @Test
    fun aRecordingBelongsToTheWalkThatWasNoticed() {
        val start = 1_800_000_000_000
        val noticed = RecordingInfo("detected-30000000", Source.WATCH, Sport.WALK, start, "UTC")
        val recorded = RecordingInfo("a", Source.WATCH, Sport.RUN, start + 60_000, "UTC")
        assertTrue(noticed.noticed)
        assertTrue(sameWorkout(noticed, 1_800_000, recorded, 1_700_000))
        assertFalse(sameWorkout(recorded.copy(id = "b"), 1_800_000, recorded, 1_700_000))
        assertFalse(sameWorkout(noticed, 1_800_000, recorded.copy(sport = Sport.RIDE), 1_700_000))
    }

    @Test
    fun twoRidesWithACoffeeBecomeOne() {
        val start = 1_800_000_000_000
        fun ride(id: String, from: Long, source: Source) =
            Recording(
                RecordingInfo(id, source, Sport.RIDE, start + from, "UTC"),
                (0..600).map {
                    // 5 m/s to the north.
                    TrackPoint(it * 1000L, (from / 1000 + it) * 5 / 111_195.0, 0.0, 10.0, 5.0)
                },
                mapOf(Stream.STEPS to listOf(Sample(600_000, 10.0, source))),
                listOf(Mark(600_000, MarkType.END)),
            )
        val merged = merge(listOf(ride("b", 1_800_000, Source.WATCH), ride("a", 0, Source.PHONE)))
        assertEquals(
            listOf(
                MarkType.PAUSE to 600_000L,
                MarkType.RESUME to 1_800_000L,
                MarkType.END to 2_400_000L,
            ),
            merged.marks.map { it.type to it.timeMs },
        )
        assertEquals(20.0, merged.streams.getValue(Stream.STEPS).last().value, 0.0)
        val result = analyse(merged, Profile(), 2026)
        // The way during the break doesn't count, and neither does its time.
        assertEquals(6000.0, result.distance, 60.0)
        assertEquals(1_200_000.0, result.movingMs.toDouble(), 30_000.0)
    }

    @Test
    fun theHeightBeforeGpsHasSettledIsNotClimbed() {
        fun climbedFrom(first: Double) =
            Recording(
                    RecordingInfo("a", Source.IMPORT, Sport.RUN, 0, "UTC"),
                    (0..600).map { i ->
                        val height = if (i < 20) first else 440 + i * 0.02
                        TrackPoint(i * 1000L, 48.0 + i * 3 * METRE, 16.0, height, 3.0)
                    },
                    marks = listOf(Mark(600_000, MarkType.END)),
                )
                .let { analyse(merge(listOf(it)), profile, 2026) }
        for (first in listOf(0.0, 410.0, 480.0)) {
            val result = climbedFrom(first)
            assertTrue(result.climbed!! < 15)
            assertTrue(result.moments.mapNotNull { it.altitude }.all { it in 439.0..453.0 })
        }
    }

    @Test
    fun twoDevicesThatDisagreeKeepTheirHeight() {
        fun by(source: Source, height: Double) =
            Recording(
                RecordingInfo(source.name, source, Sport.RUN, 0, "UTC"),
                (0..600).map { i ->
                    TrackPoint(i * 1000L, 48.0 + i * 3 * METRE, 16.0, height + i * 0.1, 3.0)
                },
                marks = listOf(Mark(600_000, MarkType.END)),
            )
        val both = merge(listOf(by(Source.PHONE, 485.0), by(Source.WATCH, 440.0)))
        assertEquals(1202, both.track.count { it.altitude != null })
    }

    @Test
    fun aHeightChangedInABreakIsNotClimbed() {
        fun up(from: Double) =
            (0..300).map { i ->
                TrackPoint(i * 1000L, 48.0 + i * 3 * METRE, 16.0, from + i * 0.1, 3.0)
            }
        fun part(id: String, startedAt: Long, height: Double) =
            Recording(
                RecordingInfo(id, Source.PHONE, Sport.RIDE, startedAt, "UTC"),
                up(height),
                marks = listOf(Mark(300_000, MarkType.END)),
            )
        // A lift goes 500 metres up in between.
        val whole = merge(listOf(part("a", 0, 200.0), part("b", 3_600_000, 730.0)))
        assertEquals(60.0, analyse(whole, profile, 2026).climbed!!, 10.0)
    }

    @Test
    fun aNoticedWalkCountsItsWholeHeartRate() {
        val recording =
            Recording(
                RecordingInfo("${RecordingInfo.NOTICED}1", Source.WATCH, Sport.WALK, 0, "UTC"),
                streams =
                    mapOf(
                        Stream.HEART_RATE to
                            (0 until 20).map { Sample(it * 60_000L, 110.0, Source.WATCH) }
                    ),
                marks = listOf(Mark(20 * 60_000L, MarkType.END)),
            )
        val result = analyse(wholeMinutes(recording), profile, 2026)
        assertEquals(20 * 60_000.0, result.zonesMs.sum().toDouble(), 15_000.0)
        assertNotNull(result.load)
    }

    @Test
    fun twoServicesKnowTheSameWorkout() {
        val a = RecordingInfo("a", Source.IMPORT, Sport.RUN, 0, "UTC")
        assertTrue(sameWorkout(a, 1_800_000, a.copy(id = "b", startedAt = 5_000), 1_790_000))

        fun of(id: String, start: Long, minutes: Long) =
            Recording(
                RecordingInfo(id, Source.IMPORT, Sport.RUN, start, "Z"),
                marks = listOf(Mark(minutes * 60_000, MarkType.END)),
            )
        val long = of("long", 0, 240)
        val run = of("run", 160 * 60_000, 80)
        assertEquals(listOf(run), withoutLongTwins(listOf(long to 14_400.0, run to 14_000.0)))
        // A hike with a short run in it is no twin of the run.
        assertEquals(2, withoutLongTwins(listOf(long to 25_000.0, run to 14_000.0)).size)
        assertEquals(2, withoutLongTwins(listOf(long to null, run to 14_000.0)).size)
    }

    @Test
    fun aBarometerThatStartsLaterFitsTheRoute() {
        val track =
            (0..1200).map { i ->
                TrackPoint(i * 1000L, 48.0 + i * 3 * METRE, 16.0, 200.0 + i * 0.1, 3.0)
            }
        fun pressureAt(height: Double) = 1013.25 * Math.pow(1 - height / 44_330, 5.255)
        val pressure =
            (600..1200).map {
                Sample(it * 1000L, pressureAt(200.0 + it * 0.1), Source.WATCH)
            }
        val result =
            analyse(
                Recording(
                    RecordingInfo("a", Source.WATCH, Sport.RIDE, 0, "UTC"),
                    track,
                    mapOf(Stream.PRESSURE to pressure),
                    listOf(Mark(1_200_000, MarkType.END)),
                ),
                profile,
                2026,
            )
        assertEquals(320.0, result.moments.mapNotNull { it.altitude }.max(), 4.0)
    }

    @Test
    fun aSlipOfTheSensorIsNoMaximum() {
        val heart =
            (0..600).map { Sample(it * 1000L, if (it == 300) 214.0 else 150.0, Source.WATCH) }
        val recording =
            Recording(
                RecordingInfo("a", Source.WATCH, Sport.RUN, 0, "UTC"),
                streams = mapOf(Stream.HEART_RATE to heart),
                marks = listOf(Mark(600_000, MarkType.END)),
            )
        assertEquals(150, analyse(recording, profile, 2026).highestHeartRate)
    }

    @Test
    fun theMaximumIsTheUsersThenTheHigherOne() {
        val born = Profile(birthYear = 1990)
        assertEquals(183, born.maxHeartRateOr(2026))
        assertEquals(183, born.copy(measuredMaxHeartRate = 170).maxHeartRateOr(2026))
        assertEquals(191, born.copy(measuredMaxHeartRate = 191).maxHeartRateOr(2026))
        assertEquals(
            180,
            born.copy(measuredMaxHeartRate = 191, maxHeartRate = 180).maxHeartRateOr(2026),
        )
    }

    @Test
    fun aZoneBeginsWhereItsLineIs() {
        for (max in listOf(180, 189, 200)) zoneStarts(max).forEachIndexed { i, start ->
            assertEquals(i + 1, zoneOf(start, max))
            assertEquals(i, zoneOf(start - 0.01, max))
        }
    }

    @Test
    fun theCadenceComesFromTheCounter() {
        // 170 steps a minute, counted every five seconds, with a pause in the middle.
        val steps = (0..120).map { Sample(it * 5000L, it * 170 / 12.0, Source.WATCH) }
        val all = cadences(steps)
        assertTrue(all.all { abs(it.second - 170) < 0.5 })
        val paused = cadences(steps, listOf(200_000L..260_000L))
        assertTrue(paused.none { it.first in 200_000L..260_000L })
        assertTrue(cadences(emptyList()).isEmpty())
    }

    @Test
    fun aStepIsSpeedByCadence() {
        assertEquals(1.0, stepLength(3.0, 180.0)!!, 1e-9)
        assertNull(stepLength(3.0, 10.0))
        assertNull(stepLength(12.0, 100.0))
    }

    @Test
    fun lapsKnowTheirStep() {
        val plan = "Test | 5 min warm-up, 2 x (300 m @ 5:20-5:40, 60 s rest)"
        val marks = listOf(300, 400, 460, 560, 620).map { Mark(it * 1000L, MarkType.LAP) }
        val recording =
            Recording(
                RecordingInfo("r", Source.WATCH, Sport.RUN, 0, "Z"),
                line(700, 3.0),
                mapOf(
                    Stream.HEART_RATE to (0..700).map { Sample(it * 1000L, 150.0, Source.WATCH) }
                ),
                marks,
                plan,
            )
        val out = java.io.StringWriter()
        val writer = RecordingWriter(out, recording.info)
        writer.planned(plan)
        assertEquals(plan, readRecording(java.io.StringReader(out.toString()))!!.planned)
        val laps = analyse(recording, profile, 2026).laps
        assertEquals(6, laps.size)
        assertEquals(900.0, laps[0].distance, 15.0)
        assertEquals(StepKind.WARM_UP, laps[0].planned!!.step.kind)
        assertEquals(2, laps[3].planned!!.round)
        assertEquals(300.0, laps[3].distance, 10.0)
        assertEquals(3.0, laps[3].speed!!, 0.1)
        assertEquals(150, laps[3].heartRate)
        assertNull(laps[5].planned)
    }

    @Test
    fun stepsSurviveMerging() {
        val plan = "Test | 2 min warm-up, 3 min @ 5:20-5:40"
        fun rec(id: String, source: Source, start: Long, marks: List<Mark>, planned: String?) =
            Recording(
                RecordingInfo(id, source, Sport.RUN, start, "Z"),
                line(400, 3.0),
                emptyMap(),
                marks,
                planned,
            )
        val laps = listOf(Mark(120_000, MarkType.LAP), Mark(300_000, MarkType.LAP))
        // The phone follows, the watch only records, and began a minute earlier.
        val both =
            merge(
                listOf(
                    rec("w", Source.WATCH, 0, emptyList(), null),
                    rec("p", Source.PHONE, 60_000, laps, plan),
                )
            )
        val first = analyse(both, profile, 2026).laps
        assertEquals(StepKind.WARM_UP, first[0].planned!!.step.kind)
        assertEquals(120_000L, first[0].timeMs)
        assertEquals(StepKind.WORK, first[1].planned!!.step.kind)
        // Something unplanned before it keeps its own lap.
        val after =
            merge(
                listOf(
                    rec("a", Source.PHONE, 0, emptyList(), null),
                    rec("b", Source.PHONE, 500_000, laps, plan),
                )
            )
        val second = analyse(after, profile, 2026).laps
        assertNull(second[0].planned)
        assertEquals(StepKind.WARM_UP, second[1].planned!!.step.kind)
        assertEquals(120_000L, second[1].timeMs)
    }

    @Test
    fun thePhoneGoesOnAfterTheWatch() {
        fun rec(source: Source, seconds: Int, vararg marks: Pair<Int, MarkType>) =
            Recording(
                RecordingInfo("$source", source, Sport.RUN, 0, "Z"),
                line(seconds, 3.0),
                marks = marks.map { (at, type) -> Mark(at * 1000L, type) },
            )
        // Finishing on the watch begins with a pause.
        val watch = rec(Source.WATCH, 610, 600 to MarkType.PAUSE, 610 to MarkType.END)
        val phone =
            rec(
                Source.PHONE,
                1230,
                900 to MarkType.PAUSE,
                960 to MarkType.RESUME,
                1200 to MarkType.PAUSE,
                1230 to MarkType.END,
            )
        val pauses = merge(listOf(watch, phone)).pauses()
        assertEquals(
            listOf(600_000L..610_000L, 900_000L..960_000L, 1_200_000L..1_230_000L),
            pauses,
        )
        // Both stopped at about the same time: the rest is the same pause.
        val short = rec(Source.PHONE, 640, 605 to MarkType.PAUSE, 640 to MarkType.END)
        assertEquals(listOf(600_000L..640_000L), merge(listOf(watch, short)).pauses())
    }

    @Test
    fun aRouteWithFewPointsHasSpeeds() {
        val sparse = line(1800, 3.0).filterIndexed { i, _ -> i % 30 == 0 }
        val track = correctTrack(sparse, Sport.RUN)
        assertEquals(5400.0, track.last().distance, 30.0)
        assertEquals(0, track.count { it.afterGap })
        assertEquals(333.0, bestEffort(track, 1000.0)!! / 1000.0, 5.0)
    }

    @Test
    fun aLongStopIsNoMissingRoute() {
        // An hour's ride with 40 minutes in a café, where nothing was written.
        val ride =
            Recording(
                RecordingInfo("w", Source.IMPORT, Sport.RIDE, 0, "Z"),
                line(1800, 5.0) +
                    line(1800, 5.0, from = 4200).map {
                        it.copy(latitude = it.latitude + 9000 * METRE)
                    },
                marks = listOf(Mark(6_000_000, MarkType.END)),
            )
        assertTrue(hasWholeRoute(ride))
        // When the file states a distance, that one is safer.
        assertFalse(hasWholeRoute(ride, 18_000.0))
    }

    @Test
    fun stepsInAPauseAreNoCadence() {
        val steps = (0..900).map { Sample(it * 1000L, it * 2.5, Source.PHONE) }
        val recording =
            Recording(
                RecordingInfo("r", Source.PHONE, Sport.RUN, 0, "Z"),
                line(600, 3.0),
                mapOf(Stream.STEPS to steps),
                listOf(
                    Mark(600_000, MarkType.PAUSE),
                    Mark(900_000, MarkType.RESUME),
                    Mark(900_000, MarkType.END),
                ),
            )
        assertEquals(150.0, analyse(recording, profile, 2026).cadence!!, 3.0)
    }

    @Test
    fun usualNeedsThreeValues() {
        assertNull(personal(listOf(1.0, 2.0)))
        val usual = personal((0..10).map { it.toDouble() })!!
        assertEquals(5.0, usual.average, 1e-9)
        assertEquals(1.0, usual.low, 1e-9)
        assertEquals(9.0, usual.high, 1e-9)
    }

    @Test
    fun anAxisHasRoundNumbers() {
        assertEquals(listOf(140.0, 160.0, 180.0), axis(131.0, 187.0, 3))
        assertEquals(listOf(300.0, 330.0, 360.0), axis(290.0, 365.0, 3, listOf(15.0, 30.0, 60.0)))
        assertEquals(listOf(5.0), axis(5.0, 5.0))
    }

    @Test
    fun anAxisEndsWithRoundNumbersAroundAll() {
        assertEquals(listOf(0.0, 500.0, 1000.0, 1500.0, 2000.0, 2500.0), ticksAround(0.0, 2260.0))
        assertEquals(
            listOf(300.0, 330.0, 360.0, 390.0),
            ticksAround(302.0, 377.0, 1.0, listOf(15.0, 30.0, 60.0)),
        )
        // Whole numbers never come twice.
        assertEquals(listOf(0.0, 1.0, 2.0), ticksAround(0.0, 2.0, 1.0))
        for (low in listOf(0.0, 0.3, 53.0, 99.5)) for (span in
            listOf(0.0, 0.2, 7.0, 81.0, 9400.0)) {
            val ticks = ticksAround(low, low + span)
            assertTrue(ticks.first() <= low + 1e-9 && ticks.last() >= low + span - 1e-9)
            assertTrue(ticks.size in 2..7)
        }
    }

    @Test
    fun aFewWrongValuesDoNotStretchTheAxis() {
        val pace = List(30) { 330.0 + it }
        assertEquals(330.0..359.0, usualSpan(pace + listOf(3700.0, 11_000.0)))
        assertEquals(330.0..359.0, usualSpan(pace))
        assertEquals(1.0..900.0, usualSpan(listOf(1.0, 2.0, 900.0)))
    }

    @Test
    fun aRunOfAnHourForAKilometreHasNoPace() {
        assertFalse(Sport.RUN.believes(0.2))
        assertTrue(Sport.RUN.believes(2.7))
        assertFalse(Sport.RIDE.believes(0.1))
        assertTrue(Sport.STRENGTH.believes(0.0))
    }
}
