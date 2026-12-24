package at.stefl.kinora

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.palette
import at.stefl.kinora.ui.BodyScreen
import at.stefl.kinora.ui.DayScreen
import at.stefl.kinora.ui.Dock
import at.stefl.kinora.ui.GearScreen
import at.stefl.kinora.ui.KinoraTheme
import at.stefl.kinora.ui.LiveScreen
import at.stefl.kinora.ui.Route
import at.stefl.kinora.ui.SettingsScreen
import at.stefl.kinora.ui.SetupScreen
import at.stefl.kinora.ui.SleepScreen
import at.stefl.kinora.ui.StrapScreen
import at.stefl.kinora.ui.Tab
import at.stefl.kinora.ui.TrainingScreen
import at.stefl.kinora.ui.Vo2maxScreen
import at.stefl.kinora.ui.WelcomeScreen
import at.stefl.kinora.ui.WorkoutScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val library = Library.of(this)
        val start = if (intent.action == START_WORKOUT) Tab.START else Tab.DAY
        setContent { KinoraTheme { Kinora(library, start) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // The widget asks for the start page while the app is already open.
        if (intent.action == START_WORKOUT) {
            setIntent(intent)
            recreate()
        }
    }

    override fun onResume() {
        super.onResume()
        RecordService.goOn(this)
        lifecycleScope.launch {
            Library.of(this@MainActivity).adopt()
            refresh(this@MainActivity)
        }
    }

    companion object {
        const val START_WORKOUT = "at.stefl.kinora.START_WORKOUT"
    }
}

@Composable
private fun Kinora(library: Library, start: Tab) {
    val settings by library.settings.data.collectAsState()
    val recorder by RecordService.current.collectAsState()
    val navigation = rememberNavController()
    var tab by rememberSaveable { mutableStateOf(start) }
    var finished by rememberSaveable { mutableStateOf<String?>(null) }

    fun open(route: Route) {
        when (route) {
            is Route.Main -> {
                tab = route.tab
                navigation.popBackStack(MAIN, inclusive = false)
            }
            is Route.Workout -> navigation.navigate("workout/${route.id}")
            Route.Settings -> navigation.navigate("settings")
            Route.Strap -> navigation.navigate("strap")
            Route.Vo2max -> navigation.navigate("vo2max")
            Route.Gear -> navigation.navigate("gear")
        }
    }

    if (!settings.welcomed) return WelcomeScreen(library)
    recorder?.let { running ->
        return LiveScreen(library, running) { finished = it }
    }
    Pages(library, navigation, tab, ::open)
    LaunchedEffect(finished) {
        finished?.let {
            finished = null
            tab = Tab.DAY
            open(Route.Workout(it))
        }
    }
}

private const val MAIN = "main"

@Composable
private fun Pages(
    library: Library,
    navigation: NavHostController,
    tab: Tab,
    open: (Route) -> Unit,
) {
    val back: () -> Unit = { navigation.popBackStack() }
    NavHost(navigation, MAIN, Modifier.fillMaxSize().background(palette.background)) {
        composable(MAIN) {
            // The pages scroll below the dock, and end above it.
            val bottom =
                (WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 104.dp)
                    .value
                    .toInt()
            Box(Modifier.fillMaxSize()) {
                when (tab) {
                    Tab.DAY -> DayScreen(library, bottom, open)
                    Tab.TRAINING -> TrainingScreen(library, bottom, open)
                    Tab.START -> SetupScreen(library, bottom, open)
                    Tab.SLEEP -> SleepScreen(library, bottom)
                    Tab.BODY -> BodyScreen(library, bottom, open)
                }
                val colours = if (tab == Tab.SLEEP) Palette.Dark else palette
                CompositionLocalProvider(LocalPalette provides colours) {
                    Dock(
                        tab,
                        Modifier.align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 10.dp),
                    ) {
                        open(Route.Main(it))
                    }
                }
            }
        }
        composable("workout/{id}") { entry ->
            WorkoutScreen(library, entry.arguments?.getString("id").orEmpty(), back)
        }
        composable("settings") { SettingsScreen(library, open, back) }
        composable("strap") { StrapScreen(library, back) }
        composable("gear") { GearScreen(library, back) }
        composable("vo2max") { Vo2maxScreen(library, back) }
    }
}
