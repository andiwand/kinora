package at.stefl.kinora.shared

import at.stefl.kinora.core.Gears
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stats
import kotlin.math.exp
import kotlin.math.sin

/** A very long workout with the widest numbers there are, to see whether the texts have room. */
object DemoLive {
    const val ACTIVE = 11_565_000L
    const val USUAL = 1_682_000L

    /** A usual run, for pictures. */
    fun usual(): LiveState {
        val wide = state(Sport.RUN)
        return wide.copy(
            distance = 5310.0,
            speed = 1000 / 312.0,
            heartRate = 151,
            steps = 4710,
            lap = 1,
            split = LiveSplit(5, 312_000, -9_000),
            splits =
                listOf(329, 324, 318, 321, 312).mapIndexed { i, s ->
                    LiveSplit(i + 1, s * 1000L, null)
                },
            laps = emptyList(),
            lapStartMs = 0,
            lapStartMetres = 0.0,
            splitStartMs = USUAL - 97_000,
            stats =
                wide.stats.copy(
                    averageHeartRate = 146,
                    highestHeartRate = 164,
                    zonesMs = listOf(60_000, 312_000, 870_000, 402_000, 38_000),
                    energy = 412.0,
                    cadence = 168,
                    altitude = DemoLoop.height(5310.0),
                    climbed = 46.0,
                    descended = 31.0,
                    heartLine =
                        (0..89).map { 132 + 14 * (1 - exp(-it / 12.0)) + 6 * sin(it / 5.0) },
                    heightLine = (0..119).map { DemoLoop.height(it / 119.0 * 5310) },
                    route = way(5310.0),
                ),
        )
    }

    /** In the third interval of a plan, a bit too slow. */
    fun guided(line: String, lap: Int): LiveState =
        usual()
            .copy(
                info = usual().info.copy(sport = workoutOf(line)?.sport ?: Sport.RUN),
                plan = workoutOf(line),
                lap = lap,
                lapStartMs = USUAL - 97_000,
                lapStartMetres = 5310.0 - 310,
            )

    fun LiveState.withShifter() =
        copy(shifter = true, gears = Gears(12, 12, 2, 2), shifterBattery = 100)

    private fun way(metres: Double) = (0..400).map { DemoLoop.at(metres * it / 401) }

    fun state(sport: Sport): LiveState {
        val metres = if (sport == Sport.RIDE) 128_400.0 else 42_195.0
        val route = way(DemoLoop.length)
        return LiveState(
            RecordingInfo("demo", Source.WATCH, sport, 0, "Z"),
            distance = metres,
            speed = if (sport == Sport.RIDE) 12.9 else 1.64,
            heartRate = 188,
            heartRateSource = Source.STRAP,
            steps = 48_412,
            lap = if (sport == Sport.STRENGTH) 24 else 4,
            split = LiveSplit(42, 634_000, -48_000),
            splits = (1..42).map { LiveSplit(it, 600_000L + it * 7919L % 60_000, null) },
            laps =
                if (sport == Sport.STRENGTH) (1..23).map { LiveLap(it, 95_000L + it * 1000, 0.0) }
                else (1..3).map { LiveLap(it, 3_725_000, 10_020.0) },
            lapStartMs = if (sport == Sport.STRENGTH) ACTIVE - 754_000 else 7_800_000,
            lapStartMetres = metres - 12_340,
            splitStartMs = ACTIVE - 120_000,
            stats =
                Stats(
                    averageHeartRate = 164,
                    highestHeartRate = 197,
                    zonesMs = listOf(120_000, 1_860_000, 5_400_000, 3_900_000, 285_000),
                    energy = 2864.0,
                    cadence = 188,
                    topSpeed = 21.4,
                    altitude = 2364.0,
                    climbed = 1204.0,
                    descended = 1187.0,
                    heartLine = (0..89).map { 160 + 14 * sin(it / 6.0) },
                    heightLine = (0..119).map { 900 + 700 * sin(it / 40.0) },
                    route = route,
                ),
        )
    }
}
