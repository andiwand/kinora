package at.stefl.kinora.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.Sync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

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
        val sport = Sport.entries.firstOrNull { it.name == intent.getStringExtra(SPORT) }
        if (intent.action == START && sport != null && ExerciseService.current.value == null)
            ExerciseService.start(this, sport)
        intent.getStringExtra(PAGE)?.let { wish.value = it }
    }

    override fun onResume() {
        super.onResume()
        ExerciseService.goOn(this)
        lifecycleScope.launch {
            Library.of(this@MainActivity).adopt()
            Sync(this@MainActivity).sendRecordings()
            Passive.register(this@MainActivity)
            Library.of(this@MainActivity).review()
            Sync(this@MainActivity).sendDays()
        }
    }

    companion object {
        const val START = "at.stefl.kinora.START"
        const val SPORT = "sport"
        const val PAGE = "page"
        const val PAGE_START = "start"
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

@Composable
private fun Kinora(library: Library, wish: MutableStateFlow<String?>) {
    val settings by library.settings.data.collectAsState()
    val recorder by ExerciseService.current.collectAsState()
    var finished by rememberSaveable { mutableStateOf<String?>(null) }
    var strap by rememberSaveable { mutableStateOf(false) }
    val running = recorder
    val done = finished
    when {
        running != null -> RunningScreen(library, running) { finished = it }
        done != null -> SummaryScreen(library, done) { finished = null }
        !settings.welcomed -> WelcomeScreen(library)
        strap -> StrapScreen(library) { strap = false }
        else -> HomeScreen(library, wish) { if (it == STRAP) strap = true else finished = it }
    }
}
