package at.stefl.kinora

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.palette
import at.stefl.kinora.ui.BodyScreen
import at.stefl.kinora.ui.DayScreen
import at.stefl.kinora.ui.Dock
import at.stefl.kinora.ui.EDGE
import at.stefl.kinora.ui.EatScreen
import at.stefl.kinora.ui.EnergyScreen
import at.stefl.kinora.ui.FoodScreen
import at.stefl.kinora.ui.FormScreen
import at.stefl.kinora.ui.GearScreen
import at.stefl.kinora.ui.GoButton
import at.stefl.kinora.ui.HeartScreen
import at.stefl.kinora.ui.KinoraTheme
import at.stefl.kinora.ui.LicencesScreen
import at.stefl.kinora.ui.LiveScreen
import at.stefl.kinora.ui.MakePlanScreen
import at.stefl.kinora.ui.MakeScreen
import at.stefl.kinora.ui.MapScreen
import at.stefl.kinora.ui.Metric
import at.stefl.kinora.ui.MetricScreen
import at.stefl.kinora.ui.PlanScreen
import at.stefl.kinora.ui.PlanTextScreen
import at.stefl.kinora.ui.PrivacyScreen
import at.stefl.kinora.ui.ProgressScreen
import at.stefl.kinora.ui.ReadinessScreen
import at.stefl.kinora.ui.Route
import at.stefl.kinora.ui.SettingsScreen
import at.stefl.kinora.ui.SetupScreen
import at.stefl.kinora.ui.ShareScreen
import at.stefl.kinora.ui.ShifterScreen
import at.stefl.kinora.ui.SleepScreen
import at.stefl.kinora.ui.StrapScreen
import at.stefl.kinora.ui.Tab
import at.stefl.kinora.ui.TrainingScreen
import at.stefl.kinora.ui.Trend
import at.stefl.kinora.ui.TrendScreen
import at.stefl.kinora.ui.Vo2maxScreen
import at.stefl.kinora.ui.WelcomeScreen
import at.stefl.kinora.ui.WorkoutScreen
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Where the widget or a question of the system wants to go. */
    private val wish = MutableStateFlow<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val library = Library.of(this)
        if (savedInstanceState == null) follow(intent)
        setContent { KinoraTheme { Kinora(library, wish) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        val old = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (old) return
        when (intent.action) {
            START_WORKOUT -> wish.value = Route.Start
            // Only fills in a text field. The user decides what happens with it.
            Intent.ACTION_SEND ->
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let {
                    wish.value = Route.PlanText(null, it.take(60_000))
                }
            Intent.ACTION_VIEW_PERMISSION_USAGE,
            WHY_HEALTH -> wish.value = Route.Privacy
        }
    }

    override fun onResume() {
        super.onResume()
        RecordService.goOn(this)
        val app = application as KinoraApp
        // Not on the thread that draws.
        app.scope.launch {
            Library.of(app).adopt()
            refresh(app)
        }
    }

    companion object {
        const val START_WORKOUT = "at.stefl.kinora.START_WORKOUT"
        private const val WHY_HEALTH = "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
    }
}

@Composable
private fun Kinora(library: Library, wish: MutableStateFlow<Route?>) {
    val settings by library.settings.data.collectAsState()
    val recorder by RecordService.current.collectAsState()
    val navigation = rememberNavController()
    var tab by rememberSaveable { mutableStateOf(Tab.DAY) }
    var finished by rememberSaveable { mutableStateOf<String?>(null) }
    var shared by rememberSaveable { mutableStateOf("") }

    fun open(route: Route) {
        when (route) {
            is Route.Main -> {
                tab = route.tab
                navigation.popBackStack(MAIN, inclusive = false)
            }
            Route.Start -> navigation.navigate("start") { launchSingleTop = true }
            is Route.Workout -> navigation.navigate("workout/${route.id}")
            is Route.Map -> navigation.navigate("map/${route.workout}")
            is Route.Share -> navigation.navigate("share/${route.workout}")
            is Route.Curve -> navigation.navigate("curve/${route.workout}/${route.metric}")
            is Route.Follow -> navigation.navigate("trend/${route.trend}")
            Route.Heart -> navigation.navigate("heart")
            Route.Energy -> navigation.navigate("energy")
            Route.Food -> navigation.navigate("food")
            is Route.Eat -> navigation.navigate("eat/${route.day}?id=${route.id.orEmpty()}")
            Route.Form -> navigation.navigate("form")
            Route.Progress -> navigation.navigate("progress")
            is Route.Make ->
                navigation.navigate("make/${route.sport}?line=${Uri.encode(route.line.orEmpty())}")
            Route.Plan -> navigation.navigate("plan")
            Route.MakePlan -> navigation.navigate("make-plan")
            is Route.PlanText -> {
                // Too long for the name of a page.
                shared = route.text
                navigation.navigate("plan-text?id=${route.id.orEmpty()}")
            }
            Route.Settings -> navigation.navigate("settings")
            Route.Strap -> navigation.navigate("strap")
            Route.Shifter -> navigation.navigate("shifter")
            Route.Vo2max -> navigation.navigate("vo2max")
            Route.Readiness -> navigation.navigate("readiness")
            Route.Gear -> navigation.navigate("gear")
            Route.Privacy -> navigation.navigate("privacy")
            Route.Licences -> navigation.navigate("licences")
        }
    }

    val asked by wish.collectAsState()
    // The answer may be wanted before anything is allowed.
    if (!settings.welcomed && asked == Route.Privacy) {
        BackHandler { wish.value = null }
        return PrivacyScreen { wish.value = null }
    }
    if (!settings.welcomed) return WelcomeScreen(library)
    recorder?.let { running ->
        return LiveScreen(library, running) { finished = it }
    }
    Pages(library, navigation, tab, shared, ::open)
    LaunchedEffect(asked) {
        asked?.let(::open)
        wish.value = null
    }
    LaunchedEffect(finished) {
        finished?.let {
            finished = null
            // Back leads to the day, and not to the page where it was started.
            open(Route.Main(Tab.DAY))
            open(Route.Workout(it))
        }
    }
}

private const val MAIN = "main"

private typealias Turn = AnimatedContentTransitionScope<NavBackStackEntry>

private val SLIDE = tween<IntOffset>(320)

// A page comes in from the side and leaves to the same side, over the one below, which moves a
// little. The swipe back, the button and the arrow all look the same. Without this the library
// fades for the arrow and shrinks the page for the swipe, which looks like closing the app.
private fun Turn.pageIn() = slideIntoContainer(SlideDirection.Start, SLIDE)

private fun Turn.pageOut() = slideOutOfContainer(SlideDirection.End, SLIDE)

private fun Turn.belowIn() = slideIntoContainer(SlideDirection.End, SLIDE) { it / 4 }

private fun Turn.belowOut() = slideOutOfContainer(SlideDirection.Start, SLIDE) { it / 4 }

/**
 * A page that takes away only itself. Without this a second tap while it slides away would take the
 * one below too, and leave an empty screen.
 */
private fun NavGraphBuilder.page(
    navigation: NavHostController,
    route: String,
    content: @Composable (entry: NavBackStackEntry, back: () -> Unit) -> Unit,
) =
    composable(route) { entry ->
        content(entry) { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() }
    }

@Composable
private fun Pages(
    library: Library,
    navigation: NavHostController,
    tab: Tab,
    shared: String,
    open: (Route) -> Unit,
) {
    NavHost(
        navigation,
        MAIN,
        Modifier.fillMaxSize().background(palette.background),
        enterTransition = { pageIn() },
        exitTransition = { belowOut() },
        popEnterTransition = { belowIn() },
        popExitTransition = { pageOut() },
        predictivePopEnterTransition = { belowIn() },
        predictivePopExitTransition = { pageOut() },
    ) {
        composable(MAIN) {
            // The first page is the day. Only from there back leaves the app.
            BackHandler(tab != Tab.DAY) { open(Route.Main(Tab.DAY)) }
            // The pages scroll below the dock, and end above it.
            val bottom =
                (WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 104.dp)
                    .value
                    .toInt()
            // What was chosen on one of them is still there after a look at another.
            val memory = rememberSaveableStateHolder()
            Box(Modifier.fillMaxSize()) {
                memory.SaveableStateProvider(tab) {
                    when (tab) {
                        Tab.DAY -> DayScreen(library, bottom, open)
                        Tab.TRAINING -> TrainingScreen(library, bottom, open)
                        Tab.SLEEP -> SleepScreen(library, bottom)
                        Tab.BODY -> BodyScreen(library, bottom, open)
                    }
                }
                val colours = if (tab == Tab.SLEEP) Palette.Dark else palette
                CompositionLocalProvider(LocalPalette provides colours) {
                    Row(
                        Modifier.align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = EDGE)
                            .padding(bottom = 10.dp),
                        Arrangement.spacedBy(10.dp),
                    ) {
                        Dock(tab, Modifier.weight(1f)) { open(Route.Main(it)) }
                        // Beside the dock it covers nothing, and it is on every page, so that the
                        // others don't move.
                        GoButton { open(Route.Start) }
                    }
                }
            }
        }
        page(navigation, "start") { _, back -> SetupScreen(library, open, back) }
        page(navigation, "workout/{id}") { entry, back ->
            WorkoutScreen(library, entry.arguments?.getString("id").orEmpty(), open, back)
        }
        page(navigation, "map/{id}") { entry, back ->
            MapScreen(library, entry.arguments?.getString("id").orEmpty(), back)
        }
        page(navigation, "share/{id}") { entry, back ->
            ShareScreen(library, entry.arguments?.getString("id").orEmpty(), back)
        }
        page(navigation, "curve/{id}/{metric}") { entry, back ->
            MetricScreen(
                library,
                entry.arguments?.getString("id").orEmpty(),
                Metric.valueOf(entry.arguments?.getString("metric") ?: Metric.HEART.name),
                back,
            )
        }
        page(navigation, "trend/{trend}") { entry, back ->
            TrendScreen(
                library,
                Trend.valueOf(entry.arguments?.getString("trend") ?: Trend.STEPS.name),
                back,
            )
        }
        page(navigation, "energy") { _, back -> EnergyScreen(library, open, back) }
        page(navigation, "food") { _, back -> FoodScreen(library, open, back) }
        page(navigation, "eat/{day}?id={id}") { entry, back ->
            EatScreen(
                library,
                entry.arguments?.getString("day")?.toLongOrNull() ?: LocalDate.now().toEpochDay(),
                entry.arguments?.getString("id")?.takeIf { it.isNotEmpty() },
                back,
            )
        }
        page(navigation, "make/{sport}?line={line}") { entry, back ->
            MakeScreen(
                library,
                Sport.valueOf(entry.arguments?.getString("sport") ?: Sport.RUN.name),
                entry.arguments?.getString("line")?.takeIf { it.isNotEmpty() },
                back,
            )
        }
        page(navigation, "plan") { _, back -> PlanScreen(library, open, back) }
        // Back to the plan, or to the page it was opened from.
        fun taken(back: () -> Unit) {
            if (!navigation.popBackStack("plan", inclusive = false)) {
                back()
                open(Route.Plan)
            }
        }
        page(navigation, "make-plan") { _, back -> MakePlanScreen(library, { taken(back) }, back) }
        page(navigation, "plan-text?id={id}") { entry, back ->
            PlanTextScreen(
                library,
                entry.arguments?.getString("id")?.takeIf { it.isNotEmpty() },
                shared,
                { taken(back) },
                back,
            )
        }
        page(navigation, "heart") { _, back -> HeartScreen(library, back) }
        page(navigation, "form") { _, back -> FormScreen(library, back) }
        page(navigation, "progress") { _, back -> ProgressScreen(library, back) }
        page(navigation, "settings") { _, back -> SettingsScreen(library, open, back) }
        page(navigation, "strap") { _, back -> StrapScreen(library, back) }
        page(navigation, "shifter") { _, back -> ShifterScreen(library, back) }
        page(navigation, "gear") { _, back -> GearScreen(library, back) }
        page(navigation, "privacy") { _, back -> PrivacyScreen(back) }
        page(navigation, "licences") { _, back -> LicencesScreen(back) }
        page(navigation, "vo2max") { _, back -> Vo2maxScreen(library, back) }
        page(navigation, "readiness") { _, back -> ReadinessScreen(library, open, back) }
    }
}
