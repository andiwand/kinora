package at.stefl.kinora.shared

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import at.stefl.kinora.core.Mark
import at.stefl.kinora.core.MarkType
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Recording
import at.stefl.kinora.core.RecordingInfo
import at.stefl.kinora.core.Sample
import at.stefl.kinora.core.Sex
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stream
import at.stefl.kinora.core.TrackPoint
import java.time.LocalDate
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Six made-up weeks of an invented person, for looking at the apps on an emulator. With `--ez years
 * true` also the runs and nights of the four years before, and with `--ez ride true` a ride of
 * yesterday with an electronic shifting.
 */
class DemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Never mix invented data into somebody's real data.
        if (Build.HARDWARE !in setOf("ranchu", "goldfish")) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            val library = Library.of(context)
            fill(library)
            if (intent.getBooleanExtra("years", false)) fillYears(library)
            if (intent.getBooleanExtra("ride", false)) library.import(ride())
            Log.i("Kinora", "demo data ready")
            pending.finish()
        }
    }

    private suspend fun fill(library: Library) {
        val random = Random(7)
        library.settings.change {
            it.copy(
                profile = Profile(Sex.MALE, 1990, 181.0, 72.4, 189),
                weekGoalKm = 25,
                floorGoal = 15,
                movingGoal = 90,
                welcomed = true,
            )
        }
        val today = LocalDate.now()
        for (back in 42L downTo 0) {
            val date = today.minusDays(back)
            val start = date.firstMinute()
            for ((i, meal) in MEALS.withIndex()) if (back > 0 || i < 2) {
                val size = 0.85 + 0.3 * random.nextDouble()
                library.store.putFood(
                    meal.copy(
                        id = "demo-$back-$i",
                        day = date.toEpochDay(),
                        time = (start + 480 + i * 240) * 60_000,
                        kcal = (meal.kcal * size).toInt().toDouble(),
                    )
                )
            }
            // Always there today, whatever the time, so that the pictures show something.
            val run = back == 0L || date.dayOfWeek.value in setOf(1, 3, 6)
            val rest = 54 - (42 - back) * 0.05 + random.nextGaussian()
            val minutes = mutableListOf<Minute>()
            for (m in 0 until 24 * 60) {
                val hour = m / 60.0
                val asleep = hour < 6.4 || hour > 23.2
                val running = run && hour >= 7.03 && hour < 7.75
                val busy =
                    if (asleep) 0.0
                    else
                        0.02 +
                            0.12 * bump(hour, 8.2) +
                            0.2 * bump(hour, 12.4) +
                            0.16 * bump(hour, 17.8)
                val steps =
                    if (running) 166 + random.nextInt(8)
                    else if (random.nextDouble() < busy) 60 + random.nextInt(50) else 0
                val phase = sin(hour * 2 * PI / 1.55)
                val heart =
                    when {
                        running -> 148 + 8 * sin(hour * 20)
                        asleep ->
                            rest +
                                (if (phase > 0.4) 8 * phase + 3 * random.nextGaussian() else 0.0) +
                                hour.coerceAtMost(6.0) * 0.5
                        steps > 0 -> rest + 38
                        else -> rest + 13 + 5 * sin(hour * 3)
                    }
                minutes +=
                    Minute(
                        start + m,
                        Source.WATCH,
                        steps,
                        if (steps > 0 && random.nextInt(14) == 0) 1.0 else 0.0,
                        steps * if (running) 1.14 else 0.76,
                        1.2 + steps * 0.045,
                        heart.toInt(),
                    )
            }
            val now = nowMinute()
            library.store.putMinutes(minutes.filter { it.minute <= now }.map { it.toRow() })
            library.store.putAsleep(
                listOf(AsleepRow(start - 52 + random.nextInt(30), start + 385 + random.nextInt(25)))
                    .filter { it.stop <= now }
            )
            library.review(0)
            if (back % 3 == 0L)
                library.store.putBody(
                    listOf(
                        BodyRow(
                            BodyKind.WEIGHT.name,
                            (start + 400) * 60_000,
                            73.6 - (42 - back) * 0.028 + random.nextGaussian() * 0.15,
                            "demo",
                        )
                    )
                )
            library.store.putBody(
                listOf(
                    BodyRow(BodyKind.RESTING_HEART_RATE.name, start * 60_000, rest, "demo"),
                    BodyRow(
                        BodyKind.VARIABILITY.name,
                        start * 60_000,
                        54 + (42 - back) * 0.15 + 4 * random.nextGaussian(),
                        "demo",
                    ),
                )
            )
            val midnight = start * 60_000
            library.store.putBody(
                listOf(
                    BodyRow(
                        BodyKind.BREATHING.name,
                        midnight,
                        15.2 + 0.4 * sin(back * 1.7),
                        "demo",
                    ),
                    BodyRow(BodyKind.OXYGEN.name, midnight, 95.6 + 0.7 * sin(back * 2.3), "demo"),
                    BodyRow(
                        BodyKind.SKIN_TEMPERATURE.name,
                        midnight,
                        33.6 + 0.4 * sin(back * 0.9),
                        "demo",
                    ),
                    BodyRow(
                        BodyKind.RAISED_HEART.name,
                        midnight,
                        (9 + 9 * sin(back * 2.9)).toInt().toDouble(),
                        "demo",
                    ),
                )
            )
            library.store.putSurroundings(
                listOf(
                    SurroundingsRow(
                        (start + 440) * 60_000,
                        6.4 + 3 * sin(back * 0.6),
                        3.8 + 3 * sin(back * 0.6),
                        72.0,
                        3.1,
                        (back % 4).toInt(),
                        "New York",
                        "demo",
                    )
                )
            )
            if (run) library.import(workout(back, start, random))
        }
        val day = LocalDate.now().toEpochDay()
        library.saveGear(GearRow("g1", "RUNNING", "Blue ones", day - 60, 412_000.0, sports = "RUN"))
        library.saveGear(
            GearRow("g2", "HIKING", "Mountain boots", day - 400, 310_000.0, sports = "HIKE")
        )
        library.saveGear(
            GearRow("g3", "BIKE", "Gravel bike", day - 900, 4_260_000.0, sports = "RIDE")
        )
        // Nobody pressed start, and there was a stop on the way.
        val ride = LocalDate.now().minusDays(1).firstMinute() + 17 * 60 + 5
        library.noticeRide(ride, ride + 14)
        library.noticeRide(ride + 19, ride + 41)
        library.recalculateAll()
    }

    private suspend fun fillYears(library: Library) {
        val random = Random(11)
        val today = LocalDate.now()
        for (back in 4 * 365L downTo 43) {
            val date = today.minusDays(back)
            // The watch lay in a drawer for a while.
            if (back in 700..790) continue
            val start = date.firstMinute()
            val season = sin(date.dayOfYear * 2 * PI / 365)
            library.store.putBody(
                listOf(
                    BodyRow(
                        BodyKind.RESTING_HEART_RATE.name,
                        start * 60_000,
                        54 + back * 0.005 + season + random.nextGaussian(),
                        "demo",
                    ),
                    BodyRow(
                        BodyKind.VARIABILITY.name,
                        start * 60_000,
                        54 - back * 0.008 - 2 * season + 5 * random.nextGaussian(),
                        "demo",
                    ),
                )
            )
            if (date.dayOfWeek.value in setOf(2, 6) && random.nextInt(4) > 0)
                library.import(workout(back, start, random))
        }
        library.recalculateAll()
    }

    /** An hour of cycling, with a shift about every half a minute. */
    private fun ride(): Recording {
        val random = Random(11)
        val start = System.currentTimeMillis() - 24 * 3_600_000L
        val rear = mutableListOf<Sample>()
        val front = mutableListOf(Sample(0, 2.0, Source.PHONE))
        var gear = 6
        for (s in 0 until 3600 step 30) {
            gear = (gear + random.nextInt(3) - 1).coerceIn(1, 12)
            if (rear.lastOrNull()?.value?.toInt() != gear)
                rear += Sample(s * 1000L, gear.toDouble(), Source.PHONE)
            if (s == 1200) front += Sample(s * 1000L, 1.0, Source.PHONE)
            if (s == 1800) front += Sample(s * 1000L, 2.0, Source.PHONE)
        }
        return Recording(
            RecordingInfo("demo-ride", Source.PHONE, Sport.RIDE, start, "America/New_York"),
            (0..3600 step 2).map {
                val metres = it * 7.4
                val (latitude, longitude) = DemoLoop.at(metres)
                TrackPoint(it * 1000L, latitude, longitude, DemoLoop.height(metres), 3.5)
            },
            mapOf(
                Stream.REAR_GEAR to rear,
                Stream.FRONT_GEAR to front,
                Stream.SHIFTER_BATTERY to listOf(Sample(0, 80.0, Source.PHONE)),
            ),
            listOf(Mark(3_600_000, MarkType.END)),
        )
    }

    private fun bump(hour: Double, at: Double) = exp(-(hour - at) * (hour - at) / 0.8)

    private fun workout(back: Long, start: Long, random: Random): Recording {
        val seconds = if (back == 0L) 2590 else 1700 + random.nextInt(1500)
        // Days of getting better, which went slower in the years before.
        val way = if (back <= 42) 42.0 - back else (42 - back) * 0.08
        val pace = 3.05 + way * 0.003 + random.nextDouble() * 0.12
        val fitness = 152 - way * 0.12
        val track = mutableListOf<TrackPoint>()
        val heart = mutableListOf<Sample>()
        val steps = mutableListOf<Sample>()
        val pressure = mutableListOf<Sample>()
        val contact = mutableListOf<Sample>()
        val bounce = mutableListOf<Sample>()
        var total = 0.0
        val style = random.nextGaussian()
        for (s in 0..seconds) {
            // A little faster and slower on the way, as people run.
            val metres = pace * (s + 9 * sin(s / 170.0) * sin(PI * s / seconds))
            val (latitude, longitude) = DemoLoop.at(metres)
            val height = DemoLoop.height(metres)
            track +=
                TrackPoint(
                    s * 1000L,
                    latitude + random.nextGaussian() / 111_195,
                    longitude + random.nextGaussian() / 84_200,
                    height + random.nextGaussian(),
                    3.5,
                )
            if (s % 2 == 0)
                heart +=
                    Sample(
                        s * 1000L,
                        fitness - 48 * exp(-s / 90.0) +
                            7.0 * s / seconds +
                            4 * sin(s / 140.0) +
                            0.6 * random.nextGaussian(),
                        Source.STRAP,
                    )
            total += 2.78 + 0.03 * style + 0.06 * sin(s / 210.0)
            if (s % 5 == 0) {
                steps += Sample(s * 1000L, total.toInt().toDouble(), Source.WATCH)
                val tired = 9.0 * s / seconds
                contact +=
                    Sample(
                        s * 1000L,
                        (243 + 4 * style + tired + 4 * random.nextGaussian()).toInt().toDouble(),
                        Source.WATCH,
                    )
                bounce += Sample(s * 1000L, 0.084 + 0.002 * style + tired / 4000, Source.WATCH)
            }
            if (s % 2 == 0)
                pressure +=
                    Sample(s * 1000L, 1013.25 * Math.pow(1 - height / 44_330, 5.255), Source.WATCH)
        }
        return Recording(
            RecordingInfo(
                "demo-$back",
                Source.WATCH,
                Sport.RUN,
                (start + 422) * 60_000,
                "America/New_York",
            ),
            track,
            mapOf(
                Stream.HEART_RATE to heart,
                Stream.STEPS to steps,
                Stream.PRESSURE to pressure,
                Stream.CONTACT to contact,
                Stream.BOUNCE to bounce,
            ),
            listOf(Mark(seconds * 1000L, MarkType.END)),
        )
    }
}

private val MEALS =
    listOf(
        FoodRow("", 0, 0, "Oats with berries", 460.0, 16.0, 68.0, 13.0),
        FoodRow("", 0, 0, "Lentil soup and bread", 640.0, 31.0, 92.0, 15.0),
        FoodRow("", 0, 0, "Pasta with vegetables", 780.0, 27.0, 112.0, 24.0),
        FoodRow("", 0, 0, "Yoghurt and nuts", 310.0, 17.0, 18.0, 19.0),
    )
