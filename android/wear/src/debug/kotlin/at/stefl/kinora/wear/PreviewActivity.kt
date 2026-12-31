package at.stefl.kinora.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.wear.compose.material3.MaterialTheme
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.DemoLive
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.livePages

class PreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sport = Sport.valueOf(intent.getStringExtra("sport") ?: "RUN")
        val plan = intent.getStringExtra("plan")
        val page = livePages(sport, plan != null)[intent.getIntExtra("page", 0)]
        val usual = intent.getBooleanExtra("usual", false)
        val live =
            if (plan != null) DemoLive.guided(plan, intent.getIntExtra("lap", 1))
            else if (usual) DemoLive.usual() else DemoLive.state(sport)
        val active = if (usual || plan != null) DemoLive.USUAL else DemoLive.ACTIVE
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalPalette provides Palette.Watch) {
                    Fixed { LiveContent(page, live, active, 190) {} }
                }
            }
        }
    }
}
