package at.stefl.kinora.wear

import android.Manifest
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.AmbientTickEffect
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.ripple
import at.stefl.kinora.core.Aim
import at.stefl.kinora.core.Intervals
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.StepKind
import at.stefl.kinora.core.Target
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.core.metreStep
import at.stefl.kinora.core.sideOf
import at.stefl.kinora.core.timeStep
import at.stefl.kinora.core.writeSteps
import at.stefl.kinora.core.zoneOf
import at.stefl.kinora.shared.Dive
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Hanken
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LivePage
import at.stefl.kinora.shared.LiveSplit
import at.stefl.kinora.shared.LiveState
import at.stefl.kinora.shared.LiveValue
import at.stefl.kinora.shared.Nearby
import at.stefl.kinora.shared.Recorder
import at.stefl.kinora.shared.ShoreView
import at.stefl.kinora.shared.StrapLink
import at.stefl.kinora.shared.StrapNow
import at.stefl.kinora.shared.Straps
import at.stefl.kinora.shared.ZONE_NAMES
import at.stefl.kinora.shared.amount
import at.stefl.kinora.shared.choices
import at.stefl.kinora.shared.drawLive
import at.stefl.kinora.shared.drawRoute
import at.stefl.kinora.shared.drawWater
import at.stefl.kinora.shared.fast
import at.stefl.kinora.shared.icon
import at.stefl.kinora.shared.intervalsOf
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.leftOf
import at.stefl.kinora.shared.livePages
import at.stefl.kinora.shared.located
import at.stefl.kinora.shared.mayUseBluetooth
import at.stefl.kinora.shared.minuteTicks
import at.stefl.kinora.shared.nameOf
import at.stefl.kinora.shared.nightShore
import at.stefl.kinora.shared.nowMinute
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.resting
import at.stefl.kinora.shared.set
import at.stefl.kinora.shared.shoreAt
import at.stefl.kinora.shared.shortTarget
import at.stefl.kinora.shared.summary
import at.stefl.kinora.shared.target
import at.stefl.kinora.shared.today
import at.stefl.kinora.shared.usual
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private fun type(size: TextUnit, weight: FontWeight = FontWeight.Normal, tight: Boolean = true) =
    TextStyle(
        fontFamily = Hanken,
        fontSize = size,
        // The font brings a lot of air above and below, too much for a small round screen.
        lineHeight = size * 1.12f,
        fontWeight = weight,
        letterSpacing = if (tight) (-0.04).em else 0.em,
    )

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, color: Color = palette.quiet) =
    Text(
        text,
        modifier,
        color = color,
        style = type(15.sp, tight = false),
        textAlign = TextAlign.Center,
    )

@Composable
private fun Big(
    text: String,
    size: Int,
    modifier: Modifier = Modifier,
    color: Color = palette.text,
) = Text(text, modifier, color = color, style = type(size.sp, FontWeight.Light), maxLines = 1)

@Composable
private fun Wide(
    text: String,
    modifier: Modifier = Modifier,
    back: Color = palette.pale,
    ink: Color = palette.text,
    below: String? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(27.dp))
            .background(back)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Names of devices are long. They get smaller, then a second line.
            Text(
                text,
                color = ink,
                style = type(if (text.length > 14) 16.sp else 19.sp, tight = false),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (below != null) Small(below)
        }
    }
}

/** What the system opens when somebody asks why Kinora wants the heart rate. */
@Composable
fun WhyScreen(onDone: () -> Unit) {
    BackHandler { onDone() }
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(
            Modifier.fillMaxSize().background(palette.background),
            state = list,
            contentPadding = PaddingValues(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { Small(stringResource(R.string.why_first), Modifier.padding(top = 18.dp)) }
            item { Small(stringResource(R.string.why_data)) }
            item { Wide(stringResource(R.string.done), onClick = onDone) }
        }
    }
}

/** The permissions, with the reason, once. Everything else works without questions. */
@Composable
fun WelcomeScreen(library: Library) {
    val context = LocalContext.current
    var second by remember { mutableStateOf(false) }
    fun done() {
        library.settings.change { it.copy(welcomed = true) }
        // This page is gone at once, and its scope with it.
        WearApp.scope.launch { Passive.register(context) }
    }
    val always = rememberLauncherForActivityResult(RequestPermission()) { done() }
    val first =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            if (context.may(PERMISSION_HEART)) second = true else done()
        }
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(
            Modifier.fillMaxSize().background(palette.background),
            state = list,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { Text("Kinora", style = type(26.sp), color = palette.text) }
            item {
                Small(
                    if (second) stringResource(R.string.why_always)
                    else stringResource(R.string.why_first)
                )
            }
            item {
                Wide(stringResource(R.string.allow), back = palette.lake, ink = palette.onLake) {
                    if (second) always.launch(PERMISSION_BACKGROUND)
                    else first.launch(PERMISSIONS.toTypedArray())
                }
            }
            item { Wide(stringResource(R.string.later)) { done() } }
        }
    }
}

@Composable
fun HomeScreen(
    library: Library,
    wish: MutableStateFlow<String?>,
    pager: PagerState,
    workouts: ScalingLazyListState,
    open: (String) -> Unit,
) {
    val asked by wish.collectAsState()
    LaunchedEffect(asked) {
        if (asked == MainActivity.PAGE_DAY) pager.scrollToPage(0)
        if (asked == MainActivity.PAGE_START) pager.scrollToPage(1)
        if (asked == MainActivity.PAGE_NIGHT) pager.scrollToPage(3)
        wish.value = null
    }
    HorizontalPagerScaffold(pager) {
        HorizontalPager(pager) { page ->
            when (page) {
                0 -> Fixed { DayPage(library) }
                1 -> Fixed { StartPage(library, pager.currentPage == 1, open) }
                2 -> WorkoutsPage(library, workouts, open)
                else -> Fixed { NightPage(library) }
            }
        }
    }
}

/**
 * A page that can't scroll. Its text is large already, and with an even larger font of the system
 * the lines would run into each other. Lists follow the system all the way.
 */
@Composable
internal fun Fixed(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // The pages were drawn for the 45 mm watch. On a smaller one everything shrinks together.
    val size = (LocalConfiguration.current.screenWidthDp / 228f).coerceAtMost(1f)
    val capped = Density(density.density * size, density.fontScale.coerceAtMost(1f))
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}

@Composable
private fun hour(): Float {
    val now by remember { minuteTicks() }.collectAsState(nowMinute())
    return remember(now) { LocalTime.now().let { it.hour + it.minute / 60f } }
}

/** Where the water starts on every page, as a part of the width: the lake stands still. */
private const val HORIZON = 0.44f

/** The lake behind buttons and lists, fainter, so that they stand out. */
@Composable
private fun Water() {
    ShoreView(shoreAt(hour(), HORIZON), Modifier.fillMaxSize().clearAndSetSemantics {})
    Box(Modifier.fillMaxSize().background(palette.background.copy(alpha = 0.6f)))
}

@Composable
private fun DayPage(library: Library) {
    val today = LocalDate.now()
    val day by remember(today) { library.watchDay(today) }.collectAsState(null)
    val settings by library.settings.data.collectAsState()
    val hour = hour()
    val p = palette
    val steps = day?.steps ?: 0
    ScreenScaffold {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            ShoreView(
                shoreAt(hour, HORIZON),
                Modifier.fillMaxSize().clearAndSetSemantics {},
            )
            Column(
                Modifier.fillMaxSize().padding(top = maxHeight * 0.445f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val known = day?.measured == true
                Row {
                    Big(
                        if (known) Format.count(steps) else Format.NONE,
                        42,
                        Modifier.alignByBaseline(),
                    )
                    Small(
                        stringResource(R.string.steps),
                        Modifier.alignByBaseline().padding(start = 5.dp),
                    )
                }
                // How much of the goal that is.
                Box(
                    Modifier.padding(bottom = 6.dp)
                        .size(76.dp, 4.dp)
                        .clip(CircleShape)
                        .background(p.pale)
                ) {
                    val part = (steps.toFloat() / settings.stepGoal).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(p.lake))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    // An hour old, it says nothing about now. One value stands for five minutes.
                    val now = (hour * 12).toInt()
                    val line = day?.heartRate.orEmpty()
                    if (line.any { it != null }) {
                        val rate = line.take(now + 1).takeLast(4).lastOrNull { it != null }
                        Fact(Icons.Body, p.heart, Format.orNone(rate))
                    }
                    day?.energy?.let { Fact(Icons.Flame, p.sun, Format.orNone(it)) }
                }
                Spacer(Modifier.height(2.dp))
                Small(
                    if (!known) stringResource(R.string.nothing_yet)
                    else
                        pluralStringResource(
                            R.plurals.moving_floors,
                            day?.floors ?: 0,
                            day?.movingMinutes ?: 0,
                            day?.floors ?: 0,
                        )
                )
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, color: Color, text: String) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(17.dp), color)
        Text(text, Modifier.padding(start = 4.dp), color = palette.text, style = type(18.sp))
    }

/** All sports at one glance. One tap starts, with wet hands too. */
@Composable
private fun StartPage(library: Library, shown: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val settings by library.settings.data.collectAsState()
    val strap = strapState(settings.strapAddress, shown)
    val missing = !context.mayAll() || context.lacksBackground()
    ScreenScaffold {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Water()
            val cell = maxWidth * 0.255f
            Column(
                Modifier.fillMaxSize().padding(top = maxHeight * 0.17f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (line in SPORTS.chunked(3)) Row(Modifier.padding(bottom = 3.dp)) {
                    for (sport in line) SportButton(sport, cell) {
                        // Only asks when there is something to choose from.
                        if (settings.choices(sport).isNotEmpty()) open(CHOOSE + sport.name)
                        else ExerciseService.start(context, sport)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Intervals and what is planned, for every sport.
                    Box(
                        Modifier.clip(CircleShape)
                            .background(palette.pale)
                            .clickable(role = Role.Button) { open(CHOOSE) }
                            .padding(horizontal = 15.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            Icons.Lap,
                            stringResource(R.string.follow),
                            Modifier.size(20.dp),
                            palette.text,
                        )
                    }
                    Row(
                        Modifier.clip(CircleShape)
                            .clickable(role = Role.Button) { open(SETTINGS) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (settings.strapAddress != null) {
                            val beating = strap.rate
                            val here = strap.connected
                            Icon(
                                if (here) Icons.Heart else Icons.Body,
                                stringResource(R.string.strap),
                                Modifier.size(17.dp),
                                if (here) palette.heart else palette.quiet,
                            )
                            Text(
                                beating?.toString() ?: if (here) "" else "…",
                                Modifier.padding(start = 4.dp, end = 12.dp),
                                color = palette.text,
                                style = type(16.sp),
                            )
                        }
                        Icon(
                            Icons.Gear,
                            stringResource(R.string.settings),
                            Modifier.size(20.dp),
                            // Something is missing there.
                            if (missing) palette.sun else palette.quiet,
                        )
                    }
                }
            }
        }
    }
}

private val SPORTS =
    listOf(Sport.RUN, Sport.WALK, Sport.RIDE, Sport.HIKE, Sport.STRENGTH, Sport.OTHER)

@Composable
private fun SportButton(sport: Sport, size: Dp, onClick: () -> Unit) =
    Column(
        Modifier.width(size)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(size * 0.8f)
                .clip(CircleShape)
                .background(if (sport == Sport.RUN) Color(0xFF1C626B) else palette.pale),
            contentAlignment = Alignment.Center,
        ) {
            Icon(sport.icon, null, Modifier.size(size * 0.47f), palette.text)
        }
        Text(
            stringResource(sport.label),
            color = palette.quiet,
            style = type(13.sp, tight = false),
            maxLines = 1,
        )
    }

/** What belongs to this watch alone. Goals and the profile come from the phone. */
@Composable
fun SettingsScreen(library: Library, open: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val settings by library.settings.data.collectAsState()
    var missing by remember { mutableStateOf(!context.mayAll()) }
    var notAlways by remember { mutableStateOf(context.lacksBackground()) }
    fun answered() {
        missing = !context.mayAll()
        notAlways = context.lacksBackground()
        WearApp.scope.launch { Passive.register(context) }
    }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { answered() }
    val always = rememberLauncherForActivityResult(RequestPermission()) { answered() }
    BackHandler { onDone() }
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(
            Modifier.fillMaxSize().background(palette.background),
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { Small(stringResource(R.string.settings)) }
            item {
                Wide(
                    stringResource(R.string.strap),
                    below = settings.strapName ?: stringResource(R.string.strap_none),
                ) {
                    open(STRAP)
                }
            }
            if (missing)
                item {
                    Wide(
                        stringResource(R.string.allow_sensors),
                        below = stringResource(R.string.allow_sensors_hint),
                    ) {
                        ask.launch(PERMISSIONS.toTypedArray())
                    }
                }
            // The system asks for this one alone, and only after the others.
            if (notAlways)
                item {
                    Wide(
                        stringResource(R.string.allow_always),
                        below = stringResource(R.string.allow_always_hint),
                    ) {
                        always.launch(PERMISSION_BACKGROUND)
                    }
                }
            item { Small(stringResource(R.string.settings_phone), Modifier.padding(top = 6.dp)) }
        }
    }
}

/**
 * Connects to the strap while somebody looks, so that they know before the start whether it works.
 * A workout connects by itself.
 */
@Composable
private fun strapState(address: String?, shown: Boolean): StrapNow {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(address, shown) {
        if (address != null && shown)
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                StrapLink.events(context).collect {}
            }
    }
    val now by StrapLink.now.collectAsState()
    return now
}

/** What this watch has recorded. Works without a phone. */
@Composable
private fun WorkoutsPage(library: Library, list: ScalingLazyListState, open: (String) -> Unit) {
    val rows by remember { library.store.watchWorkouts() }.collectAsState(emptyList())
    ScreenScaffold(list) {
        Water()
        ScalingLazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            item { Small(stringResource(R.string.workouts), Modifier.padding(top = 18.dp)) }
            if (rows.isEmpty()) item { Small(stringResource(R.string.no_workouts)) }
            items(rows.take(30), key = { it.id }) { row ->
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(palette.pale)
                        .clickable { open(row.id) }
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val main =
                        if (row.metres > 50)
                            stringResource(R.string.km_value, Format.kilometres(row.metres))
                        else Format.clock(row.movingMs)
                    Text(main, color = palette.text, style = type(21.sp))
                    val date = Instant.ofEpochMilli(row.startedAt).atZone(ZoneId.systemDefault())
                    Small(
                        stringResource(row.kind.label) +
                            ", " +
                            date.format(DateTimeFormatter.ofPattern("EEE d MMM"))
                    )
                }
            }
        }
    }
}

/**
 * What to do today: the plan, intervals, one's own workouts, or just going. One tap starts.
 *
 * @param sport null shows what there is for every sport.
 */
@Composable
fun ChooseScreen(library: Library, sport: Sport?, open: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings by library.settings.data.collectAsState()
    var buzz by remember { mutableStateOf(settings.splitBuzz) }
    var voice by remember { mutableStateOf(settings.splitVoice) }
    BackHandler { onDone() }
    val usual = if (sport != null) settings.usual(sport) else settings.today()
    val all = if (sport != null) settings.choices(sport) else SPORTS.flatMap(settings::choices)
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(
            Modifier.fillMaxSize().background(palette.background),
            state = list,
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { Small(stringResource(sport?.label ?: R.string.follow)) }
            fun follow(workout: PlannedWorkout) = item {
                val steps = resources.summary(workout)
                Wide(
                    workout.title,
                    back = if (workout == usual) STRONG else palette.pale,
                    below =
                        if (sport != null) steps
                        else stringResource(workout.sport.label) + ": " + steps,
                ) {
                    ExerciseService.start(context, workout.sport, workout, buzz, voice)
                    onDone()
                }
            }
            if (usual != null) follow(usual)
            if (sport == null || sport in INTERVAL_SPORTS)
                item {
                    Wide(
                        stringResource(R.string.intervals),
                        back = if (sport == null && usual == null) STRONG else palette.pale,
                        below = stringResource(R.string.intervals_hint),
                    ) {
                        open(INTERVALS + sport?.name.orEmpty())
                    }
                }
            for (workout in all) if (workout != usual) follow(workout)
            if (sport != null)
                item {
                    Wide(stringResource(R.string.just_go)) {
                        ExerciseService.start(context, sport, null, buzz, voice)
                        onDone()
                    }
                }
            item {
                Cues(buzz, voice) { b, v ->
                    buzz = b
                    voice = v
                }
            }
        }
    }
}

@Composable
private fun Cues(buzz: Boolean, voice: Boolean, change: (Boolean, Boolean) -> Unit) =
    Wide(
        stringResource(R.string.cues),
        below =
            stringResource(
                when {
                    buzz && voice -> R.string.cues_both
                    buzz -> R.string.cues_buzz
                    voice -> R.string.cues_voice
                    else -> R.string.cues_none
                }
            ),
    ) {
        // Four states, one after the other.
        when {
            buzz && !voice -> change(true, true)
            buzz -> change(false, true)
            voice -> change(false, false)
            else -> change(true, false)
        }
    }

/**
 * Puts intervals together on the watch alone. The last ones of each sport are remembered, so the
 * same again is one tap.
 *
 * @param given null lets one choose the sport here.
 */
@Composable
fun IntervalsScreen(library: Library, given: Sport?, onBack: () -> Unit, onStarted: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val memory = remember { context.getSharedPreferences("intervals", Context.MODE_PRIVATE) }
    val settings by library.settings.data.collectAsState()
    var sport by rememberSaveable { mutableStateOf(given ?: Sport.RUN) }
    var value by
        rememberSaveable(sport) {
            mutableStateOf(memory.getString(sport.name, null)?.let(::intervalsOf) ?: Intervals())
        }
    var buzz by rememberSaveable { mutableStateOf(settings.splitBuzz) }
    var voice by rememberSaveable { mutableStateOf(settings.splitVoice) }
    val workout = PlannedWorkout(stringResource(R.string.intervals), sport, value.blocks())
    BackHandler { onBack() }
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(
            Modifier.fillMaxSize().background(palette.background),
            state = list,
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item { Small(stringResource(R.string.intervals)) }
            item {
                Wide(
                    stringResource(R.string.start),
                    back = STRONG,
                    below = resources.summary(workout),
                ) {
                    memory.edit { putString(sport.name, writeSteps(value.blocks())) }
                    ExerciseService.start(context, sport, workout, buzz, voice)
                    onStarted()
                }
            }
            if (given == null)
                item {
                    Wide(stringResource(sport.label), below = stringResource(R.string.sport)) {
                        sport = INTERVAL_SPORTS.after(sport)
                    }
                }
            item {
                Turn(stringResource(R.string.repeats), "${value.times} ×", value.times, 1, 1..40) {
                    value = value.copy(times = it)
                }
            }
            item {
                Wide(
                    stringResource(if (value.byMetres) R.string.by_metres else R.string.by_time),
                    below = stringResource(R.string.measured_by),
                ) {
                    value = value.copy(byMetres = !value.byMetres)
                }
            }
            item {
                val each = stringResource(R.string.each)
                val shown = resources.amount(value.work)
                if (value.byMetres)
                    Turn(each, shown, value.metres, metreStep(value.metres), 50..20_000) {
                        value = value.copy(metres = it)
                    }
                else
                    Turn(each, shown, value.seconds, timeStep(value.seconds), 15..7200) {
                        value = value.copy(seconds = it)
                    }
            }
            item {
                val rest = value.restSeconds
                Turn(
                    stringResource(R.string.rest_between),
                    Format.clock(rest * 1000L),
                    rest,
                    timeStep(rest),
                    0..1200,
                ) {
                    value = value.copy(restSeconds = it)
                }
            }
            item {
                val minutes = value.warmUpMinutes
                Turn(
                    stringResource(R.string.warm_up),
                    stringResource(R.string.minutes_short, minutes),
                    minutes,
                    5,
                    0..60,
                ) {
                    value = value.copy(warmUpMinutes = it)
                }
            }
            item {
                val minutes = value.coolDownMinutes
                Turn(
                    stringResource(R.string.cool_down),
                    stringResource(R.string.minutes_short, minutes),
                    minutes,
                    5,
                    0..60,
                ) {
                    value = value.copy(coolDownMinutes = it)
                }
            }
            item {
                Wide(
                    stringResource(
                        when (value.aim) {
                            Aim.NONE -> R.string.aim_none
                            Aim.PACE -> R.string.aim_pace
                            Aim.ZONE -> R.string.aim_zone
                        }
                    ),
                    below = stringResource(R.string.aim),
                ) {
                    value = value.copy(aim = Aim.entries.after(value.aim))
                }
            }
            if (value.aim == Aim.PACE)
                item {
                    val pace = value.pace
                    Turn(
                        stringResource(R.string.per_km),
                        Format.clock(pace * 1000L),
                        pace,
                        5,
                        150..900,
                    ) {
                        value = value.copy(pace = it)
                    }
                }
            if (value.aim == Aim.ZONE)
                item {
                    Turn(stringResource(R.string.zone), "${value.zone}", value.zone, 1, 1..5) {
                        value = value.copy(zone = it)
                    }
                }
            item {
                Cues(buzz, voice) { b, v ->
                    buzz = b
                    voice = v
                }
            }
        }
    }
}

private fun <T> List<T>.after(one: T): T = this[(indexOf(one) + 1) % size]

/** A number between less and more. Holding a side goes on by itself. */
@Composable
private fun Turn(
    label: String,
    shown: String,
    value: Int,
    step: Int,
    range: IntRange,
    change: (Int) -> Unit,
) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // To the next round number, so that 50 m more than 400 m does not lead to 550 m.
        Side("−", stringResource(R.string.less, label)) {
            change(((value - 1).floorDiv(step) * step).coerceIn(range))
        }
        Column(
            Modifier.weight(1f).padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(shown, color = palette.text, style = type(21.sp), textAlign = TextAlign.Center)
            Small(label)
        }
        Side("+", stringResource(R.string.more, label)) {
            change(((value.floorDiv(step) + 1) * step).coerceIn(range))
        }
    }

@Composable
private fun Side(sign: String, says: String, onStep: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        held = false
        delay(500)
        held = true
        while (true) {
            step()
            delay(130)
        }
    }
    Box(
        Modifier.size(48.dp)
            .clip(CircleShape)
            .background(palette.pale)
            // Letting go after holding is no step more.
            .clickable(touch, ripple(), role = Role.Button) { if (!held) step() }
            .semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            sign,
            Modifier.clearAndSetSemantics {},
            color = palette.text,
            style = type(24.sp),
        )
    }
}

/** For the one that is most likely wanted. */
private val STRONG = Color(0xFF1C626B)
private val INTERVAL_SPORTS = SPORTS - Sport.STRENGTH

const val INTERVALS = "intervals-"
const val CHOOSE = "choose-"
const val STRAP = "strap"
const val SETTINGS = "settings"

/**
 * The strap of this watch, so that it needs no phone for that either: how it is doing, or a search
 * for one. The Bluetooth settings of the watch are not needed.
 */
@Composable
fun StrapScreen(library: Library, onDone: () -> Unit) {
    val context = LocalContext.current
    val settings by library.settings.data.collectAsState()
    val found = remember { mutableStateListOf<Nearby>() }
    var searching by remember { mutableStateOf(settings.strapAddress == null) }
    var allowed by remember { mutableStateOf(context.mayUseBluetooth()) }
    val ask =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            allowed = context.mayUseBluetooth()
        }
    LaunchedEffect(allowed, searching) {
        if (allowed && searching)
            Straps(context).nearby().collect { new ->
                if (found.none { it.address == new.address }) found += new
            }
    }
    val now = strapState(settings.strapAddress, allowed && !searching)
    BackHandler {
        if (searching && settings.strapAddress != null) searching = false else onDone()
    }
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(
            Modifier.fillMaxSize().background(palette.background),
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!allowed) {
                item { Small(stringResource(R.string.strap_allow)) }
                item {
                    Wide(
                        stringResource(R.string.allow),
                        back = palette.lake,
                        ink = palette.onLake,
                    ) {
                        ask.launch(
                            arrayOf(
                                Manifest.permission.BLUETOOTH_SCAN,
                                Manifest.permission.BLUETOOTH_CONNECT,
                            )
                        )
                    }
                }
            } else if (searching) {
                item {
                    Small(
                        if (found.isEmpty()) stringResource(R.string.strap_hint)
                        else stringResource(R.string.strap_choose),
                        Modifier.padding(horizontal = 14.dp),
                    )
                }
                items(found, key = { it.address }) { strap ->
                    Wide(strap.name) {
                        library.settings.change {
                            it.copy(strapAddress = strap.address, strapName = strap.name)
                        }
                        searching = false
                    }
                }
            } else {
                item { Small(settings.strapName.orEmpty(), Modifier.padding(horizontal = 14.dp)) }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val beating = now.rate
                        if (beating != null) {
                            Icon(Icons.Heart, null, Modifier.size(20.dp), palette.heart)
                            Big("$beating", 38, Modifier.padding(start = 6.dp))
                        } else
                            Text(
                                if (now.connected) stringResource(R.string.strap_connected)
                                else stringResource(R.string.strap_searching),
                                color = palette.text,
                                style = type(20.sp),
                            )
                    }
                }
                if (!now.connected) item { Small(stringResource(R.string.strap_hint)) }
                item {
                    Wide(
                        stringResource(R.string.strap_always),
                        below =
                            stringResource(
                                if (settings.strapAlways) R.string.strap_always_on
                                else R.string.strap_always_off
                            ),
                    ) {
                        library.settings.change { it.copy(strapAlways = !it.strapAlways) }
                    }
                }
                item {
                    Wide(stringResource(R.string.strap_other)) {
                        found.clear()
                        searching = true
                    }
                }
                item {
                    Wide(stringResource(R.string.strap_forget), ink = palette.heart) {
                        library.settings.change { it.copy(strapAddress = null, strapName = null) }
                        found.clear()
                        searching = true
                    }
                }
            }
        }
    }
}

@Composable
private fun NightPage(library: Library) {
    val nights by remember { library.store.watchNights(1) }.collectAsState(emptyList())
    // An older one is not last night.
    val today = LocalDate.now().toEpochDay()
    val night =
        remember(nights, today) { nights.firstOrNull()?.takeIf { it.day == today }?.toNight() }
    ScreenScaffold {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val high = maxHeight
            val wide = maxWidth
            ShoreView(
                nightShore(HORIZON, 0.85f),
                Modifier.fillMaxSize().clearAndSetSemantics {},
            )
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(high * 0.17f))
                if (night == null) {
                    Text(
                        stringResource(R.string.no_night),
                        color = palette.text,
                        style = type(22.sp),
                    )
                    Spacer(Modifier.height(high * 0.22f))
                    Small(stringResource(R.string.no_night_hint))
                } else {
                    val (h, m) = Format.hours(night.asleep)
                    Big(
                        stringResource(R.string.hours_minutes, h, m),
                        34,
                    )
                    Spacer(Modifier.height(high * 0.09f))
                    Dive(
                        night,
                        40.dp,
                        type(11.sp).copy(color = palette.quiet),
                        2.6.dp,
                        7.dp,
                        Modifier.width(wide * 0.82f).height(high * 0.3f),
                    )
                    if (night.hasPhases)
                        Small(
                            stringResource(
                                R.string.deep_dream,
                                night.minutes(Phase.DEEP) / 60,
                                night.minutes(Phase.DEEP) % 60,
                            ),
                            Modifier.padding(top = 6.dp),
                        )
                }
            }
        }
    }
}

/**
 * While recording: the buttons to the left, then pages with everything that is known, chosen by
 * what one does. The crown turns the pages too, for wet or gloved hands.
 */
@Composable
fun RunningScreen(library: Library, recorder: Recorder, onFinished: (String?) -> Unit) {
    val live by recorder.live.collectAsState()
    val settings by library.settings.data.collectAsState()
    val pages =
        remember(recorder) {
            livePages(recorder.info.sport, recorder.live.value.plan != null)
        }
    val pager = rememberPagerState(1) { pages.size + 1 }
    val scope = rememberCoroutineScope()
    var split by remember { mutableStateOf<LiveSplit?>(null) }
    LaunchedEffect(live.split) {
        val new = live.split ?: return@LaunchedEffect
        split = new
        delay(7000)
        split = null
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by remember { mutableLongStateOf(recorder.live.value.activeMs()) }
    LaunchedEffect(recorder) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                active = recorder.live.value.activeMs()
                delay(250)
            }
        }
    }
    LaunchedEffect(recorder) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                ExerciseService.refresh()
                delay(10_000)
            }
        }
    }
    val max = settings.profile.maxHeartRateOr(LocalDate.now().year) ?: 190
    // Lowering the wrist while it saves must neither stop that nor lose the summary.
    var ending by remember(recorder) { mutableStateOf(false) }
    val context = LocalContext.current
    fun end(keep: Boolean) {
        if (ending) return
        ending = true
        WearApp.scope.launch(Dispatchers.Main) { onFinished(ExerciseService.stop(context, keep)) }
    }
    val mode = LocalAmbientModeManager.current
    if (mode?.currentAmbientMode is AmbientMode.Ambient) {
        mode.AmbientTickEffect { active = recorder.live.value.activeMs() }
        return Fixed { RestingPage(live, active) }
    }
    HorizontalPagerScaffold(pager) {
        HorizontalPager(
            pager,
            rotaryScrollableBehavior = RotaryScrollableDefaults.snapBehavior(pager),
        ) { index ->
            ScreenScaffold(timeText = {}) {
                val shown = split
                val page = pages.getOrNull(index - 1)
                Fixed {
                    when {
                        page == null ->
                            Controls(
                                recorder,
                                live,
                                ending,
                                { scope.launch { pager.animateScrollToPage(1) } },
                                ::end,
                            )
                        shown != null -> SplitPage(shown)
                        else -> LiveContent(page, live, active, max) { recorder.lap() }
                    }
                }
            }
        }
    }
}

/**
 * What stays on while the wrist is down: few pixels, once a minute. No seconds, which would be
 * wrong most of the time.
 */
@Composable
internal fun RestingPage(live: LiveState, active: Long) =
    Column(
        Modifier.fillMaxSize().background(Color.Black),
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        val dim = Color(0xFF9DB6B4)
        Text(
            stringResource(R.string.minutes_short, (active / 60_000).toInt()),
            color = dim,
            style = type(38.sp),
        )
        if (live.located)
            Text(
                stringResource(R.string.km_value, Format.kilometres(live.distance)),
                color = dim,
                style = type(26.sp),
            )
        live.progress(active)?.let { progress ->
            val resources = LocalResources.current
            Small(resources.nameOf(progress.placed), color = dim)
            progress.placed.step.target?.let { Small(resources.target(it), color = dim) }
        }
        live.heartRate?.let { Fact(Icons.Body, dim, "$it") }
    }

@Composable
internal fun LiveContent(
    page: LivePage,
    live: LiveState,
    active: Long,
    max: Int,
    lap: () -> Unit,
) =
    when (page) {
        is LivePage.Main -> MainPage(page, live, active, max)
        is LivePage.Numbers -> NumbersPage(page, live, active)
        is LivePage.Route -> RoutePage(page, live, active)
        LivePage.Heart -> HeartPage(live, max)
        LivePage.Splits -> SplitsPage(live, active)
        LivePage.Sets -> SetsPage(live, active, lap)
        LivePage.Guide -> GuidePage(live, active, max)
    }

/** One step of a plan: the ring fills while it goes by, and the middle says what is left. */
@Composable
private fun GuidePage(live: LiveState, active: Long, max: Int) {
    val p = palette
    val resources = LocalResources.current
    val progress = live.progress(active)
    val step = progress?.placed?.step
    val target = step?.target
    val side = target?.let { sideOf(it, live.speed, live.heartRate, max) }
    val beside = side != null && side != 0
    Box(Modifier.fillMaxSize().background(p.background)) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            val width = 8.dp.toPx()
            val edge = width / 2 + 4.dp.toPx()
            val arc = Size(size.width - 2 * edge, size.height - 2 * edge)
            fun ring(color: Color, part: Float) =
                drawArc(
                    color,
                    -90f,
                    360f * part,
                    false,
                    Offset(edge, edge),
                    arc,
                    style = Stroke(width, cap = StrokeCap.Round),
                )
            ring(p.pale, 1f)
            progress?.part?.let {
                val color =
                    if (step?.kind == StepKind.REST) p.moss else if (beside) p.sun else p.lake
                ring(color, it.toFloat().coerceAtLeast(0.005f))
            }
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 30.dp),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            if (progress == null) {
                Small(stringResource(R.string.steps_done), color = SOFT)
                Big(LiveValue.TIME.text(live, active), 46, color = Color.White)
                val sport = live.info.sport
                val value = if (sport == Sport.STRENGTH) sport.fast else LiveValue.DISTANCE
                Labelled(value.text(live, active), stringResource(value.label), 26)
                return@Column
            }
            Small(
                if (live.paused) stringResource(R.string.paused)
                else resources.nameOf(progress.placed),
                color = if (live.paused) p.sun else Color.White,
            )
            val left = leftOf(progress)
            Row(verticalAlignment = Alignment.Bottom) {
                Big(left, if (left.length > 5) 44 else 56, color = Color.White)
                progress.leftMetres?.let {
                    Small(
                        if (it < 995) "m" else "km",
                        Modifier.padding(start = 3.dp, bottom = 9.dp),
                        SOFT,
                    )
                }
            }
            val byHeart = target is Target.Heart || target is Target.Zone
            val fast = live.info.sport.fast
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Heart, null, Modifier.size(17.dp), p.heart)
                Text(
                    LiveValue.HEART.text(live, active),
                    Modifier.padding(start = 4.dp, end = 14.dp),
                    color = if (byHeart && beside) p.sun else Color.White,
                    style = type(if (byHeart) 30.sp else 22.sp),
                )
                Text(
                    fast.text(live, active),
                    color = if (!byHeart && beside) p.sun else Color.White,
                    style = type(if (byHeart) 22.sp else 30.sp),
                )
            }
            Small(
                when {
                    target == null -> stringResource(fast.label)
                    side == -1 -> stringResource(R.string.faster_to, resources.shortTarget(target))
                    side == 1 -> stringResource(R.string.slower_to, resources.shortTarget(target))
                    else -> resources.target(target)
                },
                color = if (beside) p.sun else SOFT,
            )
            progress.next?.let {
                Small(
                    stringResource(
                        R.string.then_step,
                        if (it.kind == StepKind.WORK) resources.amount(it)
                        else
                            resources.amount(it) +
                                " " +
                                resources.nameOf(PlannedWorkout.Placed(it, 1, 1)).lowercase(),
                    ),
                    // The ring is close here.
                    Modifier.padding(top = 5.dp, start = 16.dp, end = 16.dp),
                )
            }
        }
    }
}

private val SOFT = Color(0xFFC4D6D4)

@Composable
private fun Labelled(text: String, label: String, size: Int, modifier: Modifier = Modifier) =
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = Color.White, style = type(size.sp), maxLines = 1)
        Small(label, color = SOFT)
    }

@Composable
private fun MainPage(page: LivePage.Main, live: LiveState, active: Long, max: Int) {
    var phase by remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        // The water only moves while somebody can look at it.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                phase = (phase + 0.006f) % 1f
                delay(100)
            }
        }
    }
    val rate = live.heartRate
    val level by
        animateFloatAsState(
            if (rate == null) 0.3f else 0.3f + 0.08f * ((rate - 60f) / (max - 60)).coerceIn(0f, 1f),
            tween(2500),
            label = "level",
        )
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.background)) {
        val high = maxHeight
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            drawIntoCanvas { drawWater(it.nativeCanvas, size.width, size.height, level, phase) }
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(high * 0.1f))
            val left = page.left.text(live, active)
            val right = page.right.text(live, active)
            // The circle is narrow up here: long numbers get smaller.
            val small = if (left.length + right.length > 10) 19 else 23
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Labelled(left, stringResource(page.left.label), small)
                Labelled(right, stringResource(page.right.label), small)
            }
            val large = page.large.text(live, active)
            Big(large, if (large.length > 5) 46 else 58, color = Color.White)
            Small(
                if (live.paused) stringResource(R.string.paused)
                else stringResource(page.large.label),
                color = if (live.paused) palette.sun else SOFT,
            )
            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Heart, null, Modifier.size(19.dp), palette.heart)
                Text(
                    LiveValue.HEART.text(live, active),
                    Modifier.padding(start = 6.dp),
                    color = Color.White,
                    style = type(30.sp),
                )
            }
        }
    }
}

@Composable
private fun NumbersPage(page: LivePage.Numbers, live: LiveState, active: Long) {
    Column(
        Modifier.fillMaxSize().background(palette.background).padding(horizontal = 20.dp),
        Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        for (pair in page.values.take(4).chunked(2)) Row {
            for (value in pair) Labelled(
                value.text(live, active),
                stringResource(value.label),
                32,
                Modifier.weight(1f),
            )
        }
    }
}

/** The heart rate, with the time in each zone as a ring: the zone of this moment is lit. */
@Composable
private fun HeartPage(live: LiveState, max: Int) {
    val p = palette
    val rate = live.heartRate
    val zone = rate?.let { zoneOf(it.toDouble(), max) }
    Box(Modifier.fillMaxSize().background(p.background)) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            val width = 9.dp.toPx()
            val edge = width / 2 + 5.dp.toPx()
            val arc = Size(size.width - 2 * edge, size.height - 2 * edge)
            for (i in 0..4) drawArc(
                p.zones[i].copy(alpha = if (i == zone) 1f else 0.3f),
                150f + i * 48.6f,
                44f,
                false,
                Offset(edge, edge),
                arc,
                style = Stroke(if (i == zone) width * 1.4f else width, cap = StrokeCap.Round),
            )
        }
        Column(
            Modifier.fillMaxSize(),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            Big(LiveValue.HEART.text(live, 0), 58, color = Color.White)
            Small(
                (if (zone == null) stringResource(R.string.bpm)
                else stringResource(ZONE_NAMES[zone])) +
                    if (rate != null && live.heartRateSource == Source.STRAP)
                        ", " + stringResource(R.string.from_strap)
                    else "",
                color = if (zone == null) SOFT else p.zones[zone],
            )
            Canvas(
                Modifier.padding(vertical = 5.dp)
                    .fillMaxWidth(0.62f)
                    .height(34.dp)
                    .clearAndSetSemantics {}
            ) {
                drawLive(live.stats.heartLine, p.heart, 30.0)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Labelled(
                    LiveValue.AVERAGE_HEART.text(live, 0),
                    stringResource(LiveValue.AVERAGE_HEART.label),
                    20,
                )
                Labelled(LiveValue.ENERGY.text(live, 0), stringResource(LiveValue.ENERGY.label), 20)
            }
        }
    }
}

@Composable
private fun RoutePage(page: LivePage.Route, live: LiveState, active: Long) {
    val p = palette
    BoxWithConstraints(Modifier.fillMaxSize().background(p.background)) {
        val high = maxHeight
        if (live.stats.route.size > 1)
            Canvas(
                Modifier.align(Alignment.TopCenter)
                    .padding(top = high * 0.08f)
                    .size(high * 0.62f)
                    .clearAndSetSemantics {}
            ) {
                drawRoute(live.stats.route, p.lake, p.sun, 14.dp.toPx())
            }
        else
            Small(
                stringResource(R.string.route_waiting),
                Modifier.align(Alignment.Center).padding(bottom = 30.dp),
            )
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = high * 0.1f),
            Arrangement.spacedBy(18.dp),
        ) {
            for (value in listOf(page.left, page.right)) Labelled(
                value.text(live, active),
                stringResource(value.label),
                21,
            )
        }
    }
}

@Composable
private fun SplitsPage(live: LiveState, active: Long) {
    val onFoot = live.info.sport.onFoot
    val fastest = live.splits.minOfOrNull { it.timeMs }
    val now = if (onFoot) LiveValue.SPLIT_PACE else LiveValue.AVERAGE_SPEED
    Column(
        Modifier.fillMaxSize().background(palette.background).padding(horizontal = 46.dp),
        Arrangement.Center,
    ) {
        SplitRow(live.splits.size + 1, now.text(live, active), palette.quiet)
        for (split in live.splits.asReversed().take(4)) SplitRow(
            split.number,
            if (onFoot) Format.clock(split.timeMs) else Format.speed(1_000_000.0 / split.timeMs),
            if (split.timeMs == fastest) palette.sun else Color.White,
        )
        live.laps.lastOrNull()?.let {
            Small(
                stringResource(R.string.last_lap, it.number, Format.clock(it.timeMs)),
                Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SplitRow(number: Int, text: String, colour: Color) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Small(stringResource(R.string.km_number, number))
        Text(text, color = colour, style = type(25.sp))
    }

/** Strength training: one tap ends the set or the rest. */
@Composable
private fun SetsPage(live: LiveState, active: Long, next: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(palette.background).padding(horizontal = 34.dp),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Small(
            if (live.paused) stringResource(R.string.paused)
            else if (live.resting) stringResource(R.string.rest_after, live.set)
            else stringResource(R.string.set_number, live.set),
            color = if (live.resting || live.paused) palette.sun else SOFT,
        )
        Big(LiveValue.LAP_TIME.text(live, active), 54, color = Color.White)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Heart, null, Modifier.size(17.dp), palette.heart)
            Text(
                LiveValue.HEART.text(live, active),
                Modifier.padding(start = 5.dp, end = 14.dp),
                color = Color.White,
                style = type(23.sp),
            )
            Text(Format.clock(active), color = SOFT, style = type(23.sp))
        }
        Spacer(Modifier.height(8.dp))
        Wide(
            if (live.resting) stringResource(R.string.next_set)
            else stringResource(R.string.set_done),
            back = Color.White,
            ink = Color(0xFF0D3B45),
            onClick = next,
        )
    }
}

@Composable
private fun SplitPage(split: LiveSplit) {
    Column(
        Modifier.fillMaxSize().background(palette.background),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Small(stringResource(R.string.kilometre, split.number))
        Big(Format.clock(split.timeMs), 62)
        split.differenceMs?.let {
            val seconds = (abs(it) / 1000).toInt()
            Box(
                Modifier.clip(CircleShape)
                    .background(palette.pale)
                    .padding(horizontal = 18.dp, vertical = 7.dp)
            ) {
                Text(
                    if (it < 0) stringResource(R.string.faster, seconds)
                    else stringResource(R.string.slower, seconds),
                    color = palette.text,
                    style = type(17.sp, tight = false),
                )
            }
        }
    }
}

@Composable
private fun Controls(
    recorder: Recorder,
    live: LiveState,
    ending: Boolean,
    back: () -> Unit,
    end: (keep: Boolean) -> Unit,
) {
    var throwing by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(palette.background).padding(horizontal = 26.dp),
        Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        if (ending) Text(stringResource(R.string.saving), color = palette.text, style = type(22.sp))
        else if (throwing) {
            Small(stringResource(R.string.throw_question))
            Wide(stringResource(R.string.keep_it), back = palette.lake, ink = palette.onLake) {
                throwing = false
            }
            Wide(stringResource(R.string.throw_away), ink = palette.heart) { end(false) }
        } else if (live.paused) {
            Wide(stringResource(R.string.go_on), back = palette.lake, ink = palette.onLake) {
                recorder.resume()
                back()
            }
            Wide(stringResource(R.string.finish)) { end(true) }
            Wide(
                stringResource(R.string.throw_away),
                Modifier.padding(horizontal = 8.dp),
                ink = palette.heart,
            ) {
                throwing = true
            }
        } else {
            Wide(stringResource(R.string.pause), back = Color.White, ink = Color(0xFF0D3B45)) {
                recorder.pause()
            }
            Wide(
                stringResource(
                    if (live.progress(live.activeMs()) == null) R.string.lap else R.string.next_step
                )
            ) {
                recorder.lap()
                back()
            }
        }
    }
}

@Composable
fun SummaryScreen(library: Library, id: String, onDone: () -> Unit) {
    val row by remember(id) { library.store.watchWorkout(id) }.collectAsState(null)
    val result by produceState<WorkoutResult?>(null, id) { value = library.result(id) }
    BackHandler { onDone() }
    val list = rememberScalingLazyListState()
    ScreenScaffold(list) {
        ScalingLazyColumn(Modifier.fillMaxSize().background(palette.background), state = list) {
            val done = row
            item { Small(done?.let { stringResource(it.kind.label) }.orEmpty()) }
            if (done != null) {
                val far = done.metres > 50
                item {
                    Big(
                        if (far) stringResource(R.string.km_value, Format.kilometres(done.metres))
                        else Format.clock(done.movingMs),
                        42,
                    )
                }
                item {
                    Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(16.dp)) {
                        if (far) {
                            Value(Format.clock(done.movingMs), stringResource(R.string.time))
                            val speed = done.speed
                            if (done.kind.onFoot)
                                Value(Format.pace(speed), stringResource(R.string.per_km))
                            else Value(Format.speed(speed), stringResource(R.string.kmh))
                        }
                        done.heartRate?.let { Value("$it", stringResource(R.string.bpm)) }
                    }
                }
                item {
                    val more =
                        listOfNotNull(
                            done.climbed
                                ?.takeIf { it >= 1 }
                                ?.let { stringResource(R.string.climbed, Format.orNone(it)) },
                            done.energy?.let {
                                stringResource(R.string.kcal_value, Format.orNone(it))
                            },
                        )
                    if (more.isNotEmpty()) Small(more.joinToString(", "))
                }
                val splits = result?.splits.orEmpty().filter { it.distance >= 999 }
                items(splits) { split ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 40.dp),
                        Arrangement.SpaceBetween,
                    ) {
                        Small("${split.number}")
                        Text(
                            if (done.kind.onFoot) Format.clock((split.pace * 1000).toLong())
                            else Format.speed(1000 / split.pace),
                            color =
                                if (split.pace == splits.minOf { it.pace }) palette.sun
                                else palette.text,
                            style = type(18.sp),
                        )
                    }
                }
            }
            item {
                Wide(
                    stringResource(R.string.done),
                    Modifier.padding(horizontal = 20.dp),
                    palette.lake,
                    palette.onLake,
                    onClick = onDone,
                )
            }
        }
    }
}

@Composable
private fun Value(value: String, label: String) =
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = palette.text, style = type(22.sp))
        Small(label)
    }
