package at.stefl.kinora.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rememberAmbientModeManager
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Where a tile or a notification wants to go. */
    private val wish = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) follow(intent)
        setContent { WatchTheme { Kinora(Library.of(this), wish) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        // Opened from the list of recent apps, the wish is an old one.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action == Intent.ACTION_VIEW_PERMISSION_USAGE) wish.value = PAGE_WHY
        val sport = Sport.entries.firstOrNull { it.name == intent.getStringExtra(SPORT) }
        // Only our own notification knows this name: other apps can't start a workout.
        val own = intent.component?.className == STARTER
        if (own && sport != null && ExerciseService.current.value == null)
            ExerciseService.start(this, sport)
        if (intent.component?.className == START_PAGE) wish.value = PAGE_START
        intent.getStringExtra(PAGE)?.let { wish.value = it }
    }

    override fun onResume() {
        super.onResume()
        ExerciseService.goOn(this)
        (application as WearApp).refresh()
    }

    companion object {
        /** The alias in the manifest that nobody else may open. */
        const val STARTER = "at.stefl.kinora.wear.StartActivity"
        private const val START_PAGE = "at.stefl.kinora.wear.StartPage"
        const val SPORT = "sport"
        const val PAGE = "page"
        const val PAGE_DAY = "day"
        const val PAGE_START = "start"
        const val PAGE_NIGHT = "night"
        const val PAGE_WHY = "why"
    }
}

@Composable
private fun WatchTheme(content: @Composable () -> Unit) {
    val p = Palette.Dark
    MaterialTheme(
        colorScheme =
            ColorScheme(
                primary = p.lake,
                onPrimary = p.onLake,
                background = Color.Black,
                onBackground = p.text,
                onSurface = p.text,
                onSurfaceVariant = p.quiet,
            )
    ) {
        CompositionLocalProvider(
            LocalPalette provides p,
            LocalContentColor provides p.text,
            LocalAmbientModeManager provides rememberAmbientModeManager(),
        ) {
            AppScaffold { content() }
        }
    }
}

/** The sport behind the name of a page, or null when it is for all of them. */
private fun sportIn(page: String, name: String): Sport? =
    page.removePrefix(name).takeIf { it.isNotEmpty() }?.let(Sport::valueOf)

@Composable
private fun Kinora(library: Library, wish: MutableStateFlow<String?>) {
    val settings by library.settings.data.collectAsState()
    val recorder by ExerciseService.current.collectAsState()
    var finished by rememberSaveable { mutableStateOf<String?>(null) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    val asked by wish.collectAsState()
    // The watch face means its page, whatever was open before.
    LaunchedEffect(asked) {
        if (asked == MainActivity.PAGE_START || asked == MainActivity.PAGE_NIGHT) {
            finished = null
            page = null
        }
    }
    // Kept here, so that who looked at a workout comes back to where it was in the list.
    val pager = rememberPagerState { 4 }
    val workouts = rememberScalingLazyListState(initialCenterItemIndex = 1)
    val running = recorder
    val done = finished
    when {
        running != null ->
            RunningScreen(library, running) {
                finished = it
                // After a workout the first page comes, once its summary is closed.
                wish.value = MainActivity.PAGE_DAY
            }
        done != null -> SummaryScreen(library, done) { finished = null }
        asked == MainActivity.PAGE_WHY -> WhyScreen { wish.value = null }
        !settings.welcomed -> WelcomeScreen(library)
        page?.startsWith(CHOOSE) == true ->
            ChooseScreen(library, sportIn(page!!, CHOOSE), { page = it }) {
                wish.value = MainActivity.PAGE_START
                page = null
            }
        page?.startsWith(INTERVALS) == true -> {
            val sport = sportIn(page!!, INTERVALS)
            IntervalsScreen(library, sport, { page = CHOOSE + sport?.name.orEmpty() }) {
                wish.value = MainActivity.PAGE_START
                page = null
            }
        }
        page == STRAP -> StrapScreen(library) { page = SETTINGS }
        page == SETTINGS ->
            SettingsScreen(library, { page = it }) {
                // Back to where the settings were opened.
                wish.value = MainActivity.PAGE_START
                page = null
            }
        else ->
            HomeScreen(library, wish, pager, workouts) {
                if (it == SETTINGS || it.startsWith(CHOOSE)) page = it else finished = it
            }
    }
}
