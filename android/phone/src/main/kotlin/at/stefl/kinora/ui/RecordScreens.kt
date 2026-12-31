package at.stefl.kinora.ui

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationListener
import android.location.LocationManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import at.stefl.kinora.R
import at.stefl.kinora.RecordService
import at.stefl.kinora.core.Intervals
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.StepKind
import at.stefl.kinora.core.Target
import at.stefl.kinora.core.placeOf
import at.stefl.kinora.core.sideOf
import at.stefl.kinora.core.writeSteps
import at.stefl.kinora.core.writeWorkout
import at.stefl.kinora.core.zoneOf
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LivePage
import at.stefl.kinora.shared.LiveState
import at.stefl.kinora.shared.LiveValue
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.Recorder
import at.stefl.kinora.shared.SKY_INK
import at.stefl.kinora.shared.StrapLink
import at.stefl.kinora.shared.Sync
import at.stefl.kinora.shared.ZONE_NAMES
import at.stefl.kinora.shared.amount
import at.stefl.kinora.shared.choices
import at.stefl.kinora.shared.drawLive
import at.stefl.kinora.shared.drawWater
import at.stefl.kinora.shared.fast
import at.stefl.kinora.shared.icon
import at.stefl.kinora.shared.intervalsOf
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.leftOf
import at.stefl.kinora.shared.leftOver
import at.stefl.kinora.shared.livePages
import at.stefl.kinora.shared.located
import at.stefl.kinora.shared.nameOf
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.resting
import at.stefl.kinora.shared.set
import at.stefl.kinora.shared.summary
import at.stefl.kinora.shared.target
import at.stefl.kinora.shared.usual
import at.stefl.kinora.shared.zoneParts
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How exact the GPS is right now, in metres. Keeps it warm until the start. */
@SuppressLint("MissingPermission")
@Composable
private fun gpsAccuracy(allowed: Boolean): Float? {
    val context = LocalContext.current
    var accuracy by remember { mutableStateOf<Float?>(null) }
    var heard by remember { mutableLongStateOf(0) }
    // Only while somebody looks: the satellites cost battery.
    LifecycleStartEffect(allowed) {
        val manager = context.getSystemService(LocationManager::class.java)
        val listener = LocationListener {
            accuracy = it.accuracy
            heard = it.elapsedRealtimeNanos
        }
        if (allowed)
            manager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000,
                0f,
                context.mainExecutor,
                listener,
            )
        onStopOrDispose {
            manager.removeUpdates(listener)
            accuracy = null
        }
    }
    // What it said a while ago isn't true for ever: somebody may have gone inside.
    LaunchedEffect(heard) {
        delay(10_000)
        accuracy = null
    }
    return accuracy
}

/** Before the start: what will record, and how well. Start always works at once. */
@Composable
fun SetupScreen(library: Library, open: (Route) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by library.settings.data.collectAsState()
    val memory = remember { context.getSharedPreferences("choices", Context.MODE_PRIVATE) }
    val today = today()
    val workouts by remember { library.store.watchWorkouts() }.collectKept(emptyList())
    val made = madeIn(mondayOf(today), workouts)
    // The one of the plan of today, else the one of the last time, until somebody chooses.
    var ownSport by rememberSaveable { mutableStateOf<Sport?>(null) }
    val sport =
        ownSport
            ?: settings.leftOver(today, made).firstOrNull { it.first == today }?.second?.sport
            ?: Sport.entries.firstOrNull { it.name == memory.getString("sport", null) }
            ?: Sport.RUN
    val location = rememberPermission(PERMISSIONS_LOCATION + PERMISSIONS_STEPS + PERMISSIONS_NOTIFY)
    val mayLocate = rememberPermission(PERMISSIONS_LOCATION)
    val bluetooth = rememberPermission(PERMISSIONS_BLUETOOTH) { if (it) open(Route.Strap) }
    val accuracy = gpsAccuracy(mayLocate.granted)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(settings.strapAddress, bluetooth.granted) {
        if (settings.strapAddress != null && bluetooth.granted)
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { Sync(context).borrowStrap(8_000) }
                StrapLink.events(context).collect {}
            }
    }
    val strap by StrapLink.now.collectAsState()
    val shifter =
        shifterNow(sport == Sport.RIDE && settings.shifterAddress != null && bluetooth.granted)
    val hour = LocalTime.now().let { it.hour + it.minute / 60f }

    // What is planned today is chosen by itself. A tap changes it for this time only.
    val choices = settings.choices(sport)
    val usual = settings.usual(sport, today, made)
    // The line of a workout, empty for none, and null as long as nobody has chosen.
    var picked by rememberSaveable(sport) { mutableStateOf<String?>(null) }
    val resources = LocalResources.current
    // As they were the last time with this sport.
    var intervals by
        rememberSaveable(sport) {
            mutableStateOf(
                memory.getString(INTERVALS + sport.name, null)?.let(::intervalsOf) ?: Intervals()
            )
        }
    var naming by rememberSaveable { mutableStateOf(false) }
    val ownIntervals =
        PlannedWorkout(stringResource(R.string.intervals_name), sport, intervals.blocks())
    val chosen =
        when (picked) {
            null -> usual
            "" -> null
            INTERVALS -> ownIntervals
            else -> choices.firstOrNull { writeWorkout(it) == picked } ?: usual
        }
    var ownBuzz by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var ownVoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val buzz = ownBuzz ?: settings.splitBuzz
    val voice = ownVoice ?: settings.splitVoice

    fun start() {
        memory.edit {
            putString("sport", sport.name)
            if (picked == INTERVALS)
                putString(INTERVALS + sport.name, writeSteps(intervals.blocks()))
        }
        RecordService.start(context, sport, chosen, buzz, voice)
        picked = null
        ownSport = null
        ownBuzz = null
        ownVoice = null
    }

    val scroll = rememberScrollState()
    val shore = lake(hour)
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box {
                Lake(shore)
                Column {
                    InTheSky {
                        Row(
                            Modifier.statusBarsPadding()
                                .padding(start = 8.dp, top = 14.dp, end = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                Icons.Back,
                                stringResource(R.string.back),
                                SKY_INK,
                                onBack,
                            )
                            Text(
                                stringResource(sport.label),
                                Modifier.padding(start = 4.dp),
                                style = Type.headline,
                                color = SKY_INK,
                            )
                        }
                    }
                    Column(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(GAP)) {
                        Card(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp)) {
                            for (line in Sport.entries.chunked(3)) Row {
                                for (choice in line) {
                                    val on = choice == sport
                                    Box(
                                        Modifier.weight(1f)
                                            .height(68.dp)
                                            .clip(RoundedCornerShape(24.dp))
                                            .background(if (on) palette.lake else Color.Transparent)
                                            .selectable(on, role = Role.RadioButton) {
                                                ownSport = choice
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val ink = if (on) palette.onLake else palette.quiet
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(choice.icon, null, Modifier.size(26.dp), ink)
                                            Text(
                                                stringResource(choice.label),
                                                style = Type.label,
                                                color = ink,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Card(Modifier.fillMaxWidth(), padding = PaddingValues(21.dp, 8.dp)) {
                            Ready(
                                stringResource(R.string.gps),
                                when {
                                    !mayLocate.granted -> stringResource(R.string.gps_off)
                                    accuracy == null -> stringResource(R.string.gps_searching)
                                    else -> stringResource(R.string.gps_ready, accuracy.toInt())
                                },
                                accuracy != null && accuracy < 15,
                                if (mayLocate.granted) null else location.ask,
                            )
                            Line()
                            Ready(
                                settings.strapName ?: stringResource(R.string.strap),
                                when {
                                    strap.connected ->
                                        strap.battery?.let {
                                            stringResource(R.string.strap_battery, it)
                                        } ?: stringResource(R.string.strap_ready)
                                    settings.strapAddress == null ->
                                        stringResource(R.string.strap_none)
                                    else -> stringResource(R.string.strap_searching)
                                },
                                strap.connected,
                            ) {
                                if (bluetooth.granted) open(Route.Strap) else bluetooth.ask()
                            }
                            if (sport == Sport.RIDE && settings.shifterAddress != null) {
                                Line()
                                Ready(
                                    settings.shifterName ?: stringResource(R.string.shifter),
                                    shifterState(shifter),
                                    shifter.connected && (shifter.battery ?: 100) > SHIFTER_LOW,
                                ) {
                                    open(Route.Shifter)
                                }
                            }
                        }
                        if (sport != Sport.STRENGTH || choices.isNotEmpty())
                            Card(Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.what_today), style = Type.title)
                                Pick(
                                    stringResource(R.string.just_go),
                                    stringResource(R.string.just_go_hint),
                                    chosen == null,
                                ) {
                                    picked = ""
                                }
                                if (sport != Sport.STRENGTH) {
                                    val on = picked == INTERVALS
                                    Pick(ownIntervals.title, resources.summary(ownIntervals), on) {
                                        picked = INTERVALS
                                    }
                                    if (on) {
                                        IntervalSteppers(intervals) { intervals = it }
                                        Text(
                                            stringResource(R.string.aim),
                                            Modifier.padding(top = 10.dp),
                                        )
                                        AimParts(intervals) { intervals = it }
                                        TextButton({ naming = true }) {
                                            Text(stringResource(R.string.save_intervals))
                                        }
                                    }
                                }
                                for (workout in choices) Pick(
                                    workout.title,
                                    resources.summary(workout),
                                    picked != INTERVALS && chosen == workout,
                                ) {
                                    picked = writeWorkout(workout)
                                }
                                TextButton({ open(Route.Make(sport, null)) }) {
                                    Text(stringResource(R.string.make_workout))
                                }
                            }
                        Card(Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.cues), style = Type.title)
                            Quiet(stringResource(R.string.cues_hint))
                            Toggle(stringResource(R.string.cue_buzz), "", buzz) { ownBuzz = it }
                            Toggle(stringResource(R.string.cue_voice), "", voice) { ownVoice = it }
                        }
                        Quiet(
                            stringResource(R.string.watch_too),
                            Modifier.padding(horizontal = 12.dp),
                        )
                        // The end of the page is above the button.
                        Spacer(Modifier.navigationBarsPadding().height(108.dp))
                    }
                }
            }
        }
        SkyFade(scroll, shore, skyHeight())
        // Always in reach of the thumb, however long the page is.
        Box(
            Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = EDGE)
                .padding(bottom = 10.dp)
                .fillMaxWidth()
                .shadow(if (palette.dark) 0.dp else 14.dp, CircleShape)
                .height(76.dp)
                .clip(CircleShape)
                .background(palette.lake)
                .clickable(role = Role.Button) { start() },
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.start), style = Type.sentence, color = palette.onLake)
        }
    }
    if (naming)
        NameDialog(
            "${intervals.times} × ${resources.amount(intervals.work)}",
            { naming = false },
        ) { name ->
            val line = writeWorkout(ownIntervals.copy(title = name))
            library.settings.change {
                if (line in it.workouts) it else it.copy(workouts = it.workouts + line)
            }
            picked = line
            naming = false
        }
}

/** Stands for the intervals put together on this page. No line of a workout looks like it. */
private const val INTERVALS = "intervals|"

/** Asks what to call the intervals. [usual] is taken when nothing is written. */
@Composable
private fun NameDialog(usual: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.save_intervals)) },
        text = {
            Column {
                Text(stringResource(R.string.save_intervals_hint))
                OutlinedTextField(
                    name,
                    { name = it.take(60).replace('|', '/') },
                    Modifier.fillMaxWidth().padding(top = 14.dp),
                    label = { Text(stringResource(R.string.workout_name)) },
                    placeholder = { Text(usual) },
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        },
        confirmButton = {
            TextButton({ onSave(name.trim().ifEmpty { usual }) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Pick(title: String, text: String, on: Boolean, choose: () -> Unit) =
    Row(
        Modifier.fillMaxWidth()
            .selectable(on, role = Role.RadioButton, onClick = choose)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(on, null)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title)
            Quiet(text)
        }
    }

@Composable private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(palette.pale))

@Composable
private fun Ready(title: String, text: String, ready: Boolean, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.title)
            Quiet(text)
        }
        Box(
            Modifier.size(14.dp)
                .clip(CircleShape)
                .background(if (ready) Color(0xFF3F9D79) else palette.pale)
        )
    }
}

/**
 * While recording. The first page has to do for one glance, the others say everything else that is
 * known. The buttons stay where they are, and the water rises and falls with the heart rate.
 */
@Composable
fun LiveScreen(library: Library, recorder: Recorder, onFinished: (String?) -> Unit) {
    val context = LocalContext.current
    val live by recorder.live.collectAsState()
    val settings by library.settings.data.collectAsState()
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    var throwing by remember { mutableStateOf(false) }
    var ending by remember { mutableStateOf(false) }
    var active by remember { mutableLongStateOf(live.activeMs()) }
    LaunchedEffect(recorder) {
        while (true) {
            active = recorder.live.value.activeMs()
            delay(250)
        }
    }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    // Leaving by accident is easy with wet hands. The recording goes on in any case.
    BackHandler { asking = true }

    LiveBody(
        live,
        active,
        settings.profile.maxHeartRateOr(LocalDate.now().year) ?: 190,
        settings.onlineMap,
    ) {
        when (it) {
            LiveAction.PAUSE -> recorder.pause()
            LiveAction.RESUME -> recorder.resume()
            LiveAction.LAP -> recorder.lap()
            LiveAction.FINISH -> asking = true
        }
    }
    if (throwing)
        AlertDialog(
            onDismissRequest = { throwing = false },
            title = { Text(stringResource(R.string.throw_question)) },
            text = { Text(stringResource(R.string.throw_detail)) },
            confirmButton = {
                TextButton(
                    {
                        ending = true
                        scope.launch { onFinished(RecordService.stop(context, keep = false)) }
                    },
                    enabled = !ending,
                ) {
                    Text(stringResource(R.string.throw_away), color = palette.heart)
                }
            },
            dismissButton = {
                TextButton({ throwing = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    else if (asking)
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.finish_question)) },
            text = {
                Text(
                    stringResource(
                        R.string.finish_detail,
                        if (live.located) Format.kilometres(live.distance) else Format.NONE,
                        Format.clock(active),
                    )
                )
            },
            confirmButton = {
                TextButton(
                    {
                        ending = true
                        scope.launch { onFinished(RecordService.stop(context, keep = true)) }
                    },
                    enabled = !ending,
                ) {
                    Text(stringResource(R.string.finish))
                }
            },
            dismissButton = {
                Row {
                    TextButton({ throwing = true }, enabled = !ending) {
                        Text(stringResource(R.string.throw_away), color = palette.heart)
                    }
                    TextButton({ asking = false }) { Text(stringResource(R.string.go_on)) }
                }
            },
        )
}

internal enum class LiveAction {
    PAUSE,
    RESUME,
    LAP,
    FINISH,
}

@Composable
internal fun LiveBody(
    live: LiveState,
    active: Long,
    max: Int,
    online: Boolean,
    page: Int = 0,
    onAction: (LiveAction) -> Unit,
) {
    val density = LocalDensity.current
    val sport = live.info.sport
    val guided = live.plan != null
    val pages = remember(sport, guided, live.shifter) { livePages(sport, guided, live.shifter) }
    val pager = rememberPagerState(page) { pages.size }
    val rate = live.heartRate
    val first = pager.currentPage == 0
    val level by
        animateFloatAsState(
            if (!first) 0.17f
            else if (rate == null) 0.3f
            else 0.2f + 0.5f * ((rate - 50f) / (max - 50)).coerceIn(0f, 1f),
            tween(2000),
            label = "level",
        )
    val phase by
        rememberInfiniteTransition(label = "water")
            .animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
                label = "phase",
            )
    StatusIcons(true)

    CompositionLocalProvider(
        LocalPalette provides Palette.Dark,
        LocalContentColor provides Color.White,
        // These pages can't scroll, and their text is large already.
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.1f)),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF12333A), Color(0xFF071A1E))))
        ) {
            Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                drawIntoCanvas {
                    drawWater(it.nativeCanvas, size.width, size.height, level, phase)
                }
            }
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HorizontalPager(pager, Modifier.weight(1f)) { index ->
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when (val shown = pages[index]) {
                            is LivePage.Main -> MainPage(shown, live, active, max)
                            is LivePage.Numbers -> NumbersPage(shown, live, active)
                            is LivePage.Route -> RoutePage(shown, live, active, online)
                            LivePage.Heart -> HeartPage(live)
                            LivePage.Splits -> SplitsPage(live, active)
                            LivePage.Sets -> SetsPage(live, active)
                            LivePage.Guide -> GuidePage(live, active, max)
                        }
                    }
                }
                Row(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(8.dp)) {
                    for (i in pages.indices) Box(
                        Modifier.size(if (i == pager.currentPage) 20.dp else 8.dp, 8.dp)
                            .clip(CircleShape)
                            .background(
                                Color.White.copy(
                                    alpha = if (i == pager.currentPage) 0.9f else 0.35f
                                )
                            )
                    )
                }
                val dim = Color.White.copy(alpha = 0.15f)
                val ink = Color(0xFF0D3B45)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 20.dp),
                    Arrangement.spacedBy(16.dp),
                ) {
                    if (live.paused) {
                        LiveButton(
                            stringResource(R.string.finish),
                            Modifier.weight(1f),
                            dim,
                            Color.White,
                        ) {
                            onAction(LiveAction.FINISH)
                        }
                        LiveButton(
                            stringResource(R.string.go_on),
                            Modifier.weight(1.4f),
                            Color.White,
                            ink,
                        ) {
                            onAction(LiveAction.RESUME)
                        }
                    } else if (sport == Sport.STRENGTH) {
                        LiveButton(
                            stringResource(R.string.pause),
                            Modifier.weight(1f),
                            dim,
                            Color.White,
                        ) {
                            onAction(LiveAction.PAUSE)
                        }
                        LiveButton(
                            if (live.resting) stringResource(R.string.next_set)
                            else stringResource(R.string.set_done),
                            Modifier.weight(1.4f),
                            Color.White,
                            ink,
                        ) {
                            onAction(LiveAction.LAP)
                        }
                    } else {
                        LiveButton(
                            stringResource(
                                if (live.progress(active) == null) R.string.lap
                                else R.string.next_step
                            ),
                            Modifier.weight(1f),
                            dim,
                            Color.White,
                        ) {
                            onAction(LiveAction.LAP)
                        }
                        LiveButton(
                            stringResource(R.string.pause),
                            Modifier.weight(1.4f),
                            Color.White,
                            ink,
                        ) {
                            onAction(LiveAction.PAUSE)
                        }
                    }
                }
            }
        }
    }
}

private val SOFT = Color(0xFFC4D6D4)

/** The step under way: what is left of it, and whether one is on target. */
@Composable
private fun ColumnScope.GuidePage(live: LiveState, active: Long, max: Int) {
    val resources = LocalResources.current
    val progress = live.progress(active)
    if (progress == null) {
        val sport = live.info.sport
        val first = if (sport == Sport.STRENGTH) LiveValue.HEART else LiveValue.DISTANCE
        Quiet(stringResource(R.string.steps_done), color = SOFT)
        Text(LiveValue.TIME.text(live, active), style = Type.huge, maxLines = 1)
        Row(Modifier.fillMaxWidth()) {
            for (value in listOf(first, sport.fast)) LiveNumber(
                value.text(live, active),
                stringResource(value.label),
                Modifier.weight(1f),
            )
        }
        return
    }
    val step = progress.placed.step
    Text(
        if (live.paused) stringResource(R.string.paused) else resources.nameOf(progress.placed),
        style = Type.sentence,
        color = if (live.paused) palette.sun else Color.White,
        textAlign = TextAlign.Center,
    )
    val left = leftOf(progress)
    Text(
        left,
        style = Type.huge.copy(fontSize = if (left.length > 5) 96.sp else 128.sp),
        maxLines = 1,
    )
    Quiet(
        when {
            progress.leftMetres != null ->
                stringResource(
                    if (progress.leftMetres!! < 995) R.string.metres_left else R.string.km_left
                )
            progress.leftMs != null -> stringResource(R.string.time_left)
            else -> resources.amount(step)
        },
        color = SOFT,
    )
    progress.part?.let {
        Progress(
            it.toFloat(),
            Color.White,
            Color.White.copy(alpha = 0.2f),
            Modifier.padding(top = 14.dp),
        )
    }
    Spacer(Modifier.weight(1f))
    val target = step.target
    val byHeart = target is Target.Heart || target is Target.Zone
    val fast = live.info.sport.fast
    val main = if (byHeart) LiveValue.HEART else fast
    val side = target?.let { sideOf(it, live.speed, live.heartRate, max) }
    Row(Modifier.fillMaxWidth()) {
        LiveNumber(main.text(live, active), stringResource(main.label), Modifier.weight(1f))
        val other = if (byHeart) fast else LiveValue.HEART
        LiveNumber(other.text(live, active), stringResource(other.label), Modifier.weight(1f))
    }
    if (target != null) {
        TargetBar(target, live, max, Modifier.padding(top = 18.dp))
        Text(
            when (side) {
                null -> resources.target(target)
                0 -> stringResource(R.string.on_target, resources.target(target))
                -1 -> stringResource(R.string.faster_to, resources.target(target))
                else -> stringResource(R.string.slower_to, resources.target(target))
            },
            Modifier.padding(top = 10.dp),
            style = Type.title,
            color = if (side == null || side == 0) Color.White else palette.sun,
            textAlign = TextAlign.Center,
        )
    }
    progress.next?.let {
        Quiet(
            stringResource(
                R.string.then_step,
                listOf(
                        resources.amount(it),
                        if (it.kind == StepKind.WORK) ""
                        else resources.nameOf(PlannedWorkout.Placed(it, 1, 1)).lowercase(),
                    )
                    .filter(String::isNotEmpty)
                    .joinToString(" "),
            ),
            Modifier.padding(top = 14.dp),
            SOFT,
        )
    }
    Spacer(Modifier.weight(0.4f))
}

/** The target in the middle, and a dot for the moment. Right is always faster or harder. */
@Composable
private fun TargetBar(target: Target, live: LiveState, max: Int, modifier: Modifier) {
    val p = palette
    val place = placeOf(target, live.speed, live.heartRate, max)
    Canvas(modifier.fillMaxWidth(0.9f).height(22.dp).clearAndSetSemantics {}) {
        val round = CornerRadius(5.dp.toPx())
        val high = 10.dp.toPx()
        val top = center.y - high / 2
        drawRoundRect(
            Color.White.copy(alpha = 0.2f),
            Offset(0f, top),
            Size(size.width, high),
            round,
        )
        val from = size.width / 3
        drawRoundRect(p.moss, Offset(from, top), Size(size.width / 3, high), round)
        val (value, range) = place ?: return@Canvas
        // The range is one third of the bar, and the ends are two ranges away from the middle.
        val width = (range.endInclusive - range.start).coerceIn(0.05 * value, 60.0)
        val free = (1 + (value - range.start) / width) / 3
        // A very wide target is drawn too narrow, but on target is on the green part.
        val part = if (value in range) free.coerceIn(0.36, 0.64) else free
        val x = (part.toFloat() * size.width).coerceIn(high, size.width - high)
        drawCircle(p.background, 11.dp.toPx(), Offset(x, center.y))
        drawCircle(
            if (value in range) Color.White else p.sun,
            8.dp.toPx(),
            Offset(x, center.y),
        )
    }
}

@Composable
private fun ColumnScope.MainPage(page: LivePage.Main, live: LiveState, active: Long, max: Int) {
    Quiet(
        if (live.paused) stringResource(R.string.paused) else stringResource(page.large.label),
        color = if (live.paused) palette.sun else SOFT,
    )
    val large = page.large.text(live, active)
    Text(
        large,
        style = Type.huge.copy(fontSize = if (large.length > 5) 96.sp else 136.sp),
        maxLines = 1,
    )
    Row(Modifier.fillMaxWidth()) {
        for (value in listOf(page.left, page.right)) LiveNumber(
            value.text(live, active),
            stringResource(value.label),
            Modifier.weight(1f),
        )
    }
    live.split?.let { split ->
        val difference = split.differenceMs?.let { (it / 1000).toInt() }
        Quiet(
            stringResource(R.string.last_split, split.number, Format.clock(split.timeMs)) +
                when {
                    difference == null || difference == 0 -> ""
                    difference < 0 -> ", " + stringResource(R.string.faster, -difference)
                    else -> ", " + stringResource(R.string.slower, difference)
                },
            Modifier.padding(top = 18.dp),
            SOFT,
        )
    }
    Spacer(Modifier.weight(1f))
    val rate = live.heartRate ?: return
    val zone = zoneOf(rate.toDouble(), max)
    Text("$rate", style = Type.hero)
    Quiet(
        stringResource(R.string.bpm_zone, stringResource(ZONE_NAMES[zone]).lowercase()),
        color = SOFT,
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        for (i in 0..4) Box(
            Modifier.weight(1f)
                .height(if (i == zone) 17.dp else 9.dp)
                .clip(CircleShape)
                .background(if (i == zone) Color.White else Color.White.copy(alpha = 0.27f))
        )
    }
}

@Composable
private fun ColumnScope.NumbersPage(page: LivePage.Numbers, live: LiveState, active: Long) {
    for (pair in page.values.chunked(2)) Row(
        Modifier.fillMaxWidth().weight(1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (value in pair) Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val text = value.text(live, active)
            Text(
                text,
                style = Type.live.copy(fontSize = if (text.length > 5) 44.sp else 58.sp),
                maxLines = 1,
            )
            Quiet(stringResource(value.label), color = SOFT)
        }
    }
}

@Composable
private fun ColumnScope.HeartPage(live: LiveState) {
    val p = palette
    val stats = live.stats
    Text(LiveValue.HEART.text(live, 0), style = Type.huge)
    Quiet(
        when (live.heartRateSource) {
            Source.STRAP -> stringResource(R.string.bpm_strap)
            null -> stringResource(R.string.bpm_none)
            else -> stringResource(R.string.bpm)
        },
        color = SOFT,
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        for (value in
            listOf(LiveValue.AVERAGE_HEART, LiveValue.HIGHEST_HEART, LiveValue.ENERGY)) Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value.text(live, 0), style = Type.number)
            Quiet(stringResource(value.label), color = SOFT)
        }
    }
    Canvas(Modifier.fillMaxWidth().weight(1f).clearAndSetSemantics {}) {
        drawLive(stats.heartLine, p.heart, 30.0)
    }
    Spacer(Modifier.height(14.dp))
    val parts = live.zoneParts()
    val longest = parts.max().coerceAtLeast(0.01f)
    for (i in 4 downTo 0) BarRow(
        stringResource(ZONE_NAMES[i]),
        Format.clock(stats.zonesMs[i]),
        parts[i] / longest,
        p.zones[i],
        86.dp,
    )
}

@Composable
private fun ColumnScope.RoutePage(
    page: LivePage.Route,
    live: LiveState,
    active: Long,
    online: Boolean,
) {
    val p = palette
    val route = live.stats.route
    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(32.dp)).background(p.card)) {
        if (route.size > 1) RouteMap(route, online, Modifier.fillMaxSize(), 0, MapUse.FOLLOW)
        else
            Quiet(
                stringResource(R.string.route_waiting),
                Modifier.align(Alignment.Center).padding(32.dp),
            )
    }
    if (live.stats.heightLine.size > 1)
        Canvas(Modifier.padding(top = 14.dp).fillMaxWidth().height(64.dp).clearAndSetSemantics {}) {
            drawLive(live.stats.heightLine, p.moss, 30.0)
        }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        for (value in listOf(page.left, page.right)) LiveNumber(
            value.text(live, active),
            stringResource(value.label),
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun ColumnScope.SplitsPage(live: LiveState, active: Long) {
    val onFoot = live.info.sport.onFoot
    Quiet(stringResource(R.string.kilometres), color = SOFT)
    Column(Modifier.weight(1f).padding(top = 14.dp)) {
        fun shown(ms: Long) = if (onFoot) Format.clock(ms) else Format.speed(1_000_000.0 / ms)
        val fastest = live.splits.minOfOrNull { it.timeMs }
        val slowest = live.splits.maxOfOrNull { it.timeMs }
        // The one under way comes first, then the latest.
        val now = if (onFoot) LiveValue.SPLIT_PACE else LiveValue.AVERAGE_SPEED
        BarRow(
            "${live.splits.size + 1}",
            now.text(live, active),
            ((live.distance % 1000) / 1000).toFloat(),
            Color.White.copy(alpha = 0.5f),
            30.dp,
        )
        for (split in live.splits.asReversed().take(11)) {
            val span = (slowest!! - fastest!!).coerceAtLeast(1)
            BarRow(
                "${split.number}",
                shown(split.timeMs),
                1 - 0.45f * (split.timeMs - fastest) / span,
                if (split.timeMs == fastest) palette.sun else palette.lake,
                30.dp,
            )
        }
    }
    live.laps.lastOrNull()?.let {
        Quiet(
            stringResource(
                R.string.last_lap,
                it.number,
                Format.clock(it.timeMs),
                Format.kilometres(it.metres),
            ),
            color = SOFT,
        )
    }
}

/** Strength training: which set, and how long it or the rest takes already. */
@Composable
private fun ColumnScope.SetsPage(live: LiveState, active: Long) {
    Quiet(
        if (live.paused) stringResource(R.string.paused)
        else if (live.resting) stringResource(R.string.rest_after, live.set)
        else stringResource(R.string.set_number, live.set),
        color = if (live.resting || live.paused) palette.sun else SOFT,
    )
    Text(LiveValue.LAP_TIME.text(live, active), style = Type.huge, maxLines = 1)
    Row(Modifier.fillMaxWidth()) {
        LiveNumber(
            LiveValue.HEART.text(live, active),
            stringResource(R.string.bpm),
            Modifier.weight(1f),
        )
        LiveNumber(Format.clock(active), stringResource(R.string.time), Modifier.weight(1f))
    }
    Column(Modifier.padding(top = 26.dp).weight(1f)) {
        val sets = live.laps.filter { it.number % 2 == 1 }
        for (set in sets.asReversed().take(6)) {
            val rest = live.laps.firstOrNull { it.number == set.number + 1 }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(
                    stringResource(R.string.set_number, (set.number + 1) / 2),
                    Modifier.weight(1f),
                    style = Type.title,
                )
                Quiet(
                    Format.clock(set.timeMs) +
                        if (rest == null) ""
                        else ", " + stringResource(R.string.rest, Format.clock(rest.timeMs)),
                    color = SOFT,
                )
            }
        }
    }
    Quiet(LiveValue.ENERGY.text(live, active) + " " + stringResource(R.string.kcal), color = SOFT)
}

@Composable
private fun LiveNumber(value: String, label: String, modifier: Modifier) =
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Type.live, color = Color.White, maxLines = 1)
        Quiet(label, color = Color.White.copy(alpha = 0.8f))
    }

@Composable
private fun LiveButton(
    text: String,
    modifier: Modifier,
    back: Color,
    ink: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(82.dp)
            .clip(CircleShape)
            .background(back)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.sentence, color = ink, textAlign = TextAlign.Center)
    }
}
