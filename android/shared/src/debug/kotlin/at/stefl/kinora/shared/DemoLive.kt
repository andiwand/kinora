package at.stefl.kinora.shared

import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stats
import kotlin.math.cos
import kotlin.math.sin

/** A very long workout with the widest numbers there are, to see whether the texts have room. */
object DemoLive {
    const val ACTIVE = 11_565_000L

    fun state(sport: Sport): LiveState {
        val metres = if (sport == Sport.RIDE) 128_400.0 else 42_195.0
        val route =
            (0..200).map { i ->
                val a = i / 34.0
                val r = 0.01 * (1 + 0.25 * sin(3 * a))
                40.7825 + r * sin(a) to -73.9655 + 1.3 * r * cos(a)
            }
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
