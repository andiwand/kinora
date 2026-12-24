package at.stefl.kinora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.DemoLive
import at.stefl.kinora.ui.KinoraTheme
import at.stefl.kinora.ui.LiveBody

class PreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val sport = Sport.valueOf(intent.getStringExtra("sport") ?: "RUN")
        val page = intent.getIntExtra("page", 0)
        setContent {
            KinoraTheme {
                LiveBody(DemoLive.state(sport), DemoLive.ACTIVE, 190, online = true, page) {}
            }
        }
    }
}
