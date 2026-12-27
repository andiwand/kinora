package at.stefl.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.palette

/** The route on the whole screen. Every finger belongs to the map here, because nothing scrolls. */
@Composable
fun MapScreen(library: Library, id: String, onBack: () -> Unit) {
    val settings by library.settings.data.collectAsState()
    val result by produceKept<WorkoutResult?>(null, id) { value = library.result(id) }
    val track = remember(result) { result?.track.orEmpty().map { it.latitude to it.longitude } }
    var again by remember { mutableIntStateOf(0) }
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value.toInt()
    Box(Modifier.fillMaxSize().background(palette.pale)) {
        RouteMap(
            track,
            settings.onlineMap,
            Modifier.fillMaxSize(),
            below + 8,
            MapUse.FREE,
            again,
        )
        Row(
            Modifier.statusBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.SpaceBetween,
        ) {
            Box(Modifier.clip(CircleShape).background(palette.card.copy(alpha = 0.9f))) {
                IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
            }
            Box(Modifier.clip(CircleShape).background(palette.card.copy(alpha = 0.9f))) {
                IconButton(Icons.Whole, stringResource(R.string.whole_route)) { again++ }
            }
        }
    }
}
