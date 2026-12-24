package at.stefl.kinora

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Palette
import java.time.LocalDate

/** Today on the home screen: steps, what else counts, and a way to start. */
class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val library = Library.of(context)
        val day = library.day(LocalDate.now())
        val goal = library.settings.data.value.stepGoal
        provideContent { Content(day, goal) }
    }

    private fun both(choose: (Palette) -> Color) =
        ColorProvider(choose(Palette.Light), choose(Palette.Dark))

    @Composable
    private fun Content(day: DayResult, goal: Int) {
        val context = LocalContext.current
        val quiet = TextStyle(both { it.quiet }, 14.sp)
        Column(
            GlanceModifier.fillMaxSize()
                .background(both { it.card })
                .cornerRadius(28.dp)
                .padding(18.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
        ) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(
                        if (day.measured) Format.count(day.steps) else Format.NONE,
                        style = TextStyle(both { it.text }, 28.sp),
                    )
                    Text(context.getString(R.string.steps), style = quiet)
                }
                Text(
                    context.getString(R.string.start),
                    GlanceModifier.background(both { it.lake })
                        .cornerRadius(24.dp)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .clickable(
                            actionStartActivity(
                                Intent(context, MainActivity::class.java)
                                    .setAction(MainActivity.START_WORKOUT)
                            )
                        ),
                    TextStyle(both { it.onLake }, 16.sp, FontWeight.Medium),
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            LinearProgressIndicator(
                (day.steps.toFloat() / goal).coerceIn(0f, 1f),
                GlanceModifier.fillMaxWidth().height(8.dp),
                both { it.lake },
                both { it.pale },
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(
                if (!day.measured) context.getString(R.string.say_nothing_yet)
                else
                    context.resources.getQuantityString(
                        R.plurals.widget_line,
                        day.floors,
                        day.movingMinutes,
                        day.floors,
                    ),
                style = quiet,
            )
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = TodayWidget()
}
