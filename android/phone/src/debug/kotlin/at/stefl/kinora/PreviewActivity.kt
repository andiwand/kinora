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
        val usual = intent.getBooleanExtra("usual", false)
        val plan = intent.getStringExtra("plan")
        val live =
            if (plan != null) DemoLive.guided(plan, intent.getIntExtra("lap", 1))
            else if (usual) DemoLive.usual()
            else if (intent.getBooleanExtra("shifter", false))
                with(DemoLive) { state(sport).withShifter() }
            else DemoLive.state(sport)
        val active = if (usual || plan != null) DemoLive.USUAL else DemoLive.ACTIVE
        setContent {
            KinoraTheme {
                LiveBody(live, active, 190, online = true, page) {}
            }
        }
    }
}
