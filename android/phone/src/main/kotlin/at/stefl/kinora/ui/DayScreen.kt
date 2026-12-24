package at.stefl.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.BodyKind
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.NightRow
import at.stefl.kinora.shared.SettingsData
import at.stefl.kinora.shared.Shore
import at.stefl.kinora.shared.ShoreView
import at.stefl.kinora.shared.Sky
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.minuteTicks
import at.stefl.kinora.shared.nowMinute
import at.stefl.kinora.shared.palette
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.launch

fun dateOf(time: Long): LocalDate =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

fun clockOf(minute: Long): String =
    Instant.ofEpochSecond(minute * 60)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("H:mm"))

fun mondayOf(date: LocalDate): LocalDate =
    date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

@Composable
fun hoursText(minutes: Long): String {
    val (h, m) = Format.hours(minutes)
    return if (h == 0L) stringResource(R.string.minutes_short, m)
    else stringResource(R.string.hours_minutes, h, m)
}

/** The shore for an hour of the day. The sun climbs until noon, at night the moon takes over. */
fun shoreAt(
    steps: List<Int>,
    hour: Float,
    dark: Boolean,
    horizon: Float,
    height: Float,
    floor: Int?,
    /** Where the sun or moon stands, for places where text would meet it. */
    bodyX: Float? = null,
): Shore {
    val night = hour < 5 || hour >= 21.5f
    val sky =
        when {
            dark || night -> Sky.NIGHT
            hour < 9 -> Sky.DAWN
            hour < 16 -> Sky.DAY
            else -> Sky.DUSK
        }
    val climb = if (night) 0.75f else sin(((hour - 5) / 16.5f) * PI).toFloat()
    return Shore(
        sky,
        steps,
        hour,
        horizon,
        height,
        moon = night,
        bodyX = bodyX ?: if (night) 0.76f else (hour / 24).coerceIn(0.1f, 0.9f),
        bodyY = horizon - height * (0.36f + 0.46f * climb),
        floor = floor,
    )
}

@Composable
fun DayScreen(library: Library, bottom: Int, open: (Route) -> Unit) {
    val today = LocalDate.now()
    val day by remember(today) { library.watchDay(today) }.collectAsState(null)
    val settings by library.settings.data.collectAsState()
    val workouts by remember { library.store.watchWorkouts() }.collectAsState(emptyList())
    val nights by remember { library.store.watchNights(1) }.collectAsState(emptyList())
    val now by remember { minuteTicks() }.collectAsState(nowMinute())
    val time = remember(now) { LocalTime.now() }
    val hour = time.hour + time.minute / 60f
    val night = nights.firstOrNull()?.takeIf { it.day == today.toEpochDay() }
    val own = workouts.filter { dateOf(it.startedAt) == today }
    val morning = hour < 11 && own.isEmpty() && night != null

    BoxWithConstraints(Modifier.fillMaxSize().background(palette.background)) {
        val width = maxWidth
        val scroll = rememberScrollState()
        Column(Modifier.verticalScroll(scroll)) {
            Box {
                val shore =
                    shoreAt(
                        day?.stepsByHour.orEmpty(),
                        hour,
                        palette.dark,
                        0.72f,
                        0.227f,
                        palette.background.toArgb(),
                    )
                ShoreView(
                    shore,
                    Modifier.fillMaxWidth().aspectRatio(300f / 330).clearAndSetSemantics {},
                )
                StatusIcons(shore.sky.dark)
                val ink = if (shore.sky.dark) Color(0xFFE6F0EE) else Color(0xFF17302F)
                Column(Modifier.statusBarsPadding().padding(start = 32.dp, top = 14.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f).padding(top = 12.dp)) {
                            Quiet(
                                today.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
                                color = ink.copy(alpha = 0.75f),
                            )
                            Text(
                                headline(hour, day, night, own, settings),
                                Modifier.padding(top = 4.dp).width(290.dp),
                                style = Type.headline,
                                color = ink,
                            )
                        }
                        Box(Modifier.padding(end = 10.dp)) {
                            IconButton(Icons.Gear, stringResource(R.string.settings), ink) {
                                open(Route.Settings)
                            }
                        }
                    }
                }
                Column(
                    Modifier.padding(top = width * (250f / 300)).padding(horizontal = EDGE),
                    verticalArrangement = Arrangement.spacedBy(GAP),
                ) {
                    if (morning) NightCard(night) { open(Route.Main(Tab.SLEEP)) }
                    TodayPlan(library, workouts) { open(Route.Main(Tab.START)) }
                    RingsCard(day, settings, open)
                    TwoCards(library, day, settings, open)
                    if (settings.trackFood) FoodCard(library, day, settings) { open(Route.Food) }
                    own.forEach { WorkoutCard(it) { open(Route.Workout(it.id)) } }
                    DetectedCards(library, open)
                    if (day?.measured == true)
                        StepsCard(day!!, hour.toInt()) { open(Route.Follow(Trend.STEPS)) }
                    if (day?.heartRate?.any { it != null } == true)
                        HeartCard(day!!) { open(Route.Heart) }
                    WeekGoals(library, day, settings) { open(Route.Follow(Trend.STEPS)) }
                    if (!morning && night != null) NightCard(night) { open(Route.Main(Tab.SLEEP)) }
                    Spacer(Modifier.height(bottom.dp))
                }
            }
        }
        TopFade(scroll)
    }
}

/** First a sentence, then numbers: what matters most right now. */
@Composable
private fun headline(
    hour: Float,
    day: DayResult?,
    night: NightRow?,
    workouts: List<WorkoutRow>,
    settings: SettingsData,
): String {
    val steps = day?.steps ?: 0
    val first = workouts.lastOrNull()
    val sleep = night?.toNight()?.asleep
    return when {
        hour >= 22 -> stringResource(R.string.say_night)
        first != null && steps >= settings.stepGoal && day!!.movingMinutes >= settings.movingGoal ->
            stringResource(R.string.say_goals_workout)
        first != null -> {
            val sport = stringResource(first.kind.label).lowercase()
            if (
                first.startedAt.let {
                    dateOf(it).atStartOfDay(ZoneId.systemDefault()).toEpochSecond() * 1000 +
                        10 * 3_600_000L > it
                }
            )
                stringResource(R.string.say_early_workout, sport)
            else stringResource(R.string.say_workout, sport)
        }
        hour < 11 && sleep != null && sleep >= settings.sleepGoalMinutes - 45 ->
            stringResource(R.string.say_rested)
        hour < 11 && sleep != null -> stringResource(R.string.say_short_night)
        hour < 11 -> stringResource(R.string.say_morning)
        steps >= settings.stepGoal -> stringResource(R.string.say_goal)
        day?.measured != true -> stringResource(R.string.say_nothing_yet)
        hour > 17 && steps < settings.stepGoal / 2 -> stringResource(R.string.say_evening_quiet)
        // The part of the goal that belongs to this hour, when the day goes from 7 to 21.
        steps >= settings.stepGoal * (hour - 7) / 14 * 0.8f -> stringResource(R.string.say_on_way)
        else -> stringResource(R.string.say_quiet)
    }
}

@Composable
private fun RingsCard(day: DayResult?, settings: SettingsData, open: (Route) -> Unit) {
    val counting = rememberPermission(PERMISSIONS_STEPS)
    fun follow(trend: Trend) =
        Modifier.clip(RoundedCornerShape(14.dp)).clickable { open(Route.Follow(trend)) }
    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Rings(
                (day?.steps ?: 0).toFloat() / settings.stepGoal,
                (day?.movingMinutes ?: 0).toFloat() / settings.movingGoal,
                (day?.floors ?: 0).toFloat() / settings.floorGoal,
                Modifier.size(148.dp).clearAndSetSemantics {},
            )
            Column(Modifier.padding(start = 22.dp), Arrangement.spacedBy(4.dp)) {
                val known = day?.measured == true
                Box(follow(Trend.STEPS)) {
                    Number(
                        if (known) Format.count(day.steps) else Format.NONE,
                        stringResource(R.string.steps),
                    )
                }
                Box(follow(Trend.MOVING)) {
                    Number(
                        if (known) "${day.movingMinutes}" else Format.NONE,
                        pluralStringResource(
                            R.plurals.of_minutes,
                            settings.movingGoal,
                            settings.movingGoal,
                        ),
                        small = true,
                    )
                }
                Box(follow(Trend.FLOORS)) {
                    Number(
                        if (known) "${day.floors}" else Format.NONE,
                        pluralStringResource(
                            R.plurals.of_floors,
                            settings.floorGoal,
                            settings.floorGoal,
                        ),
                        small = true,
                    )
                }
            }
        }
        if (!counting.granted)
            Pill(
                stringResource(R.string.count_steps),
                Modifier.padding(top = 14.dp),
                onClick = counting.ask,
            )
    }
}

@Composable
private fun TwoCards(
    library: Library,
    day: DayResult?,
    settings: SettingsData,
    open: (Route) -> Unit,
) {
    val heart = day?.heartRate?.filterNotNull().orEmpty()
    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(GAP)) {
        if (heart.isNotEmpty())
            Card(Modifier.weight(1f).fillMaxHeight(), { open(Route.Heart) }) {
                Quiet(stringResource(R.string.heart_last))
                Number("${heart.last()}", stringResource(R.string.bpm))
                Spark(
                    heart.takeLast(36).map { it.toDouble() },
                    palette.heart,
                    Modifier.padding(top = 8.dp),
                )
            }
        else {
            val weight by remember {
                library.store.watchBody(BodyKind.WEIGHT.name, 20)
            }
                .collectAsState(emptyList())
            Card(Modifier.weight(1f).fillMaxHeight(), { open(Route.Main(Tab.BODY)) }) {
                Quiet(stringResource(R.string.weight))
                Number(
                    weight.firstOrNull()?.let { Format.decimal(it.value, 1) } ?: "–",
                    stringResource(R.string.kg),
                )
                Spark(
                    weight.reversed().map { it.value },
                    palette.moss,
                    Modifier.padding(top = 8.dp),
                )
            }
        }
        val needsProfile = day != null && day.energy == null
        Card(
            Modifier.weight(1f).fillMaxHeight(),
            { open(if (needsProfile) Route.Settings else Route.Energy) },
        ) {
            Quiet(stringResource(R.string.burned))
            if (needsProfile)
                Quiet(stringResource(R.string.needs_profile), Modifier.padding(top = 4.dp))
            else {
                Number(Format.orNone(day?.energy), stringResource(R.string.kcal))
                Progress(
                    ((day?.activeEnergy ?: 0.0) / (day?.energy ?: 1.0)).toFloat(),
                    palette.sun,
                    palette.pale,
                    Modifier.padding(top = 16.dp),
                )
                val expected = rememberExpected(library, day)
                if (expected != null || day?.activeEnergy != null) {
                    Quiet(
                        if (expected != null)
                            stringResource(R.string.by_tonight, about(expected.likely))
                        else
                            stringResource(
                                R.string.active_energy,
                                Format.orNone(day?.activeEnergy),
                            ),
                        Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun WorkoutCard(row: WorkoutRow, date: Boolean = false, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth(), onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row.shape.isNotEmpty())
                RouteShape(row.shape, Modifier.padding(end = 18.dp).size(54.dp))
            Column {
                Text(titleOf(row), style = Type.title)
                Quiet(
                    listOfNotNull(
                            if (date)
                                dateOf(row.startedAt).format(DateTimeFormatter.ofPattern("d MMM"))
                            else null,
                            if (row.metres > 50)
                                stringResource(R.string.km_value, Format.kilometres(row.metres))
                            else null,
                            Format.clock(row.movingMs),
                            if (row.kind == Sport.RUN && row.speed != null)
                                stringResource(R.string.per_km_value, Format.pace(row.speed))
                            else null,
                        )
                        .joinToString(", ")
                )
            }
        }
    }
}

/** What the user called it, or the time of the day and the sport. */
@Composable
fun titleOf(row: WorkoutRow): String {
    row.title?.let {
        return it
    }
    val sport = stringResource(row.kind.label)
    val hour = Instant.ofEpochMilli(row.startedAt).atZone(ZoneId.systemDefault()).hour
    return when (hour) {
        in 5..10 -> stringResource(R.string.title_morning, sport.lowercase())
        in 11..13 -> stringResource(R.string.title_noon, sport.lowercase())
        in 14..17 -> stringResource(R.string.title_afternoon, sport.lowercase())
        in 18..22 -> stringResource(R.string.title_evening, sport.lowercase())
        else -> stringResource(R.string.title_night, sport.lowercase())
    }
}

@Composable
private fun DetectedCards(library: Library, open: (Route) -> Unit) {
    val found by remember {
        library.store.watchOpenDetected(nowMinute() - 2 * 24 * 60)
    }
        .collectAsState(emptyList())
    val settings by library.settings.data.collectAsState()
    if (settings.addNoticed) return
    val scope = rememberCoroutineScope()
    found.firstOrNull()?.let { row ->
        Card(Modifier.fillMaxWidth()) {
            Text(
                if (row.sport == Sport.RIDE.name) stringResource(R.string.was_ride)
                else if (row.sport == Sport.RUN.name) stringResource(R.string.was_run)
                else stringResource(R.string.was_walk),
                style = Type.title,
            )
            Quiet(
                if (row.steps == 0)
                    stringResource(
                        R.string.detected_ride,
                        clockOf(row.start),
                        (row.stop - row.start).toInt(),
                    )
                else
                    stringResource(
                        R.string.detected_detail,
                        clockOf(row.start),
                        (row.stop - row.start).toInt(),
                        Format.count(row.steps),
                    )
            )
            FlowRow(
                Modifier.padding(top = 14.dp),
                Arrangement.spacedBy(10.dp),
                Arrangement.spacedBy(10.dp),
            ) {
                Pill(stringResource(R.string.keep_it), strong = true) {
                    scope.launch { library.keep(row)?.let { open(Route.Workout(it.workout)) } }
                }
                Pill(stringResource(R.string.not_a_workout)) {
                    scope.launch { library.store.answer(row.start, 2) }
                }
            }
        }
    }
}

@Composable
private fun StepsCard(day: DayResult, hour: Int, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth(), onClick) {
        CardTitle(stringResource(R.string.steps_by_hour), Format.count(day.steps))
        HourBars(day.stepsByHour, hour, Modifier.padding(top = 10.dp))
        HourLabels()
    }
}

@Composable
private fun HeartCard(day: DayResult, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth(), onClick) {
        CardTitle(
            stringResource(R.string.heart_today),
            stringResource(R.string.from_to, day.lowestHeartRate ?: 0, day.highestHeartRate ?: 0),
        )
        Curve(
            day.heartRate.map { it?.toDouble() },
            palette.heart,
            Modifier.padding(top = 10.dp),
            low = 40.0,
        )
        HourLabels()
    }
}

@Composable
private fun WeekGoals(
    library: Library,
    day: DayResult?,
    settings: SettingsData,
    onClick: () -> Unit,
) {
    val monday = mondayOf(LocalDate.now())
    val before by
        produceState(emptyList<Float>(), day?.steps, settings.stepGoal) {
            value =
                (0L..6L).map { i ->
                    val date = monday.plusDays(i)
                    if (date.isAfter(LocalDate.now())) 0f
                    else library.day(date).steps.toFloat() / settings.stepGoal
                }
        }
    Card(Modifier.fillMaxWidth(), onClick) {
        CardTitle(stringResource(R.string.goals_week), "${before.count { it >= 1 }}/7")
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) {
            for (i in 0..6) {
                val date = monday.plusDays(i.toLong())
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SmallRing(before.getOrElse(i) { 0f }, Modifier.size(38.dp))
                    Text(
                        date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                        style = Type.label,
                        color = if (date == LocalDate.now()) palette.text else palette.quiet,
                        fontWeight = if (date == LocalDate.now()) FontWeight.Bold else null,
                    )
                }
            }
        }
    }
}

@Composable
fun NightCard(row: NightRow, onClick: () -> Unit) {
    val night = remember(row) { row.toNight() }
    Card(Modifier.fillMaxWidth(), onClick) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Column {
                Quiet(stringResource(R.string.last_night))
                Number(hoursText(night.asleep))
            }
            Quiet(stringResource(R.string.clock_span, clockOf(night.from), clockOf(night.to)))
        }
        if (night.hasPhases) PhaseBars(night, Modifier.padding(top = 14.dp))
    }
}
