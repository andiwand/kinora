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
        val page = livePages(sport)[intent.getIntExtra("page", 0)]
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalPalette provides Palette.Dark) {
                    Fixed { LiveContent(page, DemoLive.state(sport), DemoLive.ACTIVE, 190) {} }
                }
            }
        }
    }
}
