package at.stefl.kinora.wear

import android.content.Context
import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.degrees
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders.Arc
import androidx.wear.protolayout.LayoutElementBuilders.ArcLine
import androidx.wear.protolayout.LayoutElementBuilders.Box
import androidx.wear.protolayout.LayoutElementBuilders.Column
import androidx.wear.protolayout.LayoutElementBuilders.FontStyle
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.LayoutElementBuilders.Spacer
import androidx.wear.protolayout.LayoutElementBuilders.Text
import androidx.wear.protolayout.ModifiersBuilders.Background
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.ModifiersBuilders.Corner
import androidx.wear.protolayout.ModifiersBuilders.Modifiers
import androidx.wear.protolayout.ModifiersBuilders.Padding
import androidx.wear.protolayout.ResourceBuilders.Resources
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.tiles.RequestBuilders.ResourcesRequest
import androidx.wear.tiles.RequestBuilders.TileRequest
import androidx.wear.tiles.TileBuilders.Tile
import androidx.wear.tiles.TileService
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import java.time.LocalDate

/** The day with its step goal as a ring, and a button that starts a workout. */
class TodayTile : TileService() {
    override fun onTileRequest(request: TileRequest) = SuspendToFutureAdapter.launchFuture {
        val library = Library.of(this@TodayTile)
        val day = library.day(LocalDate.now())
        Tile.Builder()
            .setResourcesVersion("1")
            .setFreshnessIntervalMillis(15 * 60_000L)
            .setTileTimeline(
                Timeline.fromLayoutElement(layout(day, library.settings.data.value.stepGoal))
            )
            .build()
    }

    override fun onTileResourcesRequest(request: ResourcesRequest) =
        SuspendToFutureAdapter.launchFuture {
            Resources.Builder().setVersion("1").build()
        }

    private fun open(action: String?) =
        Clickable.Builder()
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(MainActivity::class.java.name)
                            .apply {
                                if (action != null)
                                    addKeyToExtraMapping(
                                        MainActivity.PAGE,
                                        ActionBuilders.stringExtra(action),
                                    )
                            }
                            .build()
                    )
                    .build()
            )
            .build()

    private fun text(value: String, size: Float, colour: Long) =
        Text.Builder()
            .setText(value)
            .setFontStyle(
                FontStyle.Builder().setSize(sp(size)).setColor(argb(colour.toInt())).build()
            )
            .build()

    private fun arc(degrees: Float, colour: Long) =
        Arc.Builder()
            .setAnchorAngle(degrees(0f))
            .setAnchorType(androidx.wear.protolayout.LayoutElementBuilders.ARC_ANCHOR_START)
            .addContent(
                ArcLine.Builder()
                    .setLength(degrees(degrees))
                    .setThickness(dp(6f))
                    .setColor(argb(colour.toInt()))
                    .build()
            )
            .build()

    private fun layout(day: DayResult, goal: Int): LayoutElement {
        val context: Context = this
        val part = (day.steps.toFloat() / goal).coerceIn(0f, 1f)
        val start =
            Box.Builder()
                .setModifiers(
                    Modifiers.Builder()
                        .setClickable(open(MainActivity.PAGE_START))
                        .setBackground(
                            Background.Builder()
                                .setColor(argb(0xFF1C626B.toInt()))
                                .setCorner(Corner.Builder().setRadius(dp(26f)).build())
                                .build()
                        )
                        .setPadding(
                            Padding.Builder()
                                .setStart(dp(30f))
                                .setEnd(dp(30f))
                                .setTop(dp(12f))
                                .setBottom(dp(12f))
                                .build()
                        )
                        .build()
                )
                .addContent(text(context.getString(R.string.start), 17f, 0xFFFFFFFF))
                .build()
        return Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setModifiers(Modifiers.Builder().setClickable(open(null)).build())
            .addContent(arc(360f, 0xFF16353B))
            .apply { if (part > 0) addContent(arc(360f * part, 0xFF63B3B1)) }
            .addContent(
                Column.Builder()
                    .addContent(
                        text(
                            if (day.measured) Format.count(day.steps) else Format.NONE,
                            38f,
                            0xFFE6F0EE,
                        )
                    )
                    .addContent(text(context.getString(R.string.steps), 15f, 0xFF9DB6B4))
                    .addContent(Spacer.Builder().setHeight(dp(4f)).build())
                    .addContent(
                        text(
                            if (day.measured)
                                context.getString(R.string.minutes_moving, day.movingMinutes)
                            else context.getString(R.string.nothing_yet),
                            15f,
                            0xFF9DB6B4,
                        )
                    )
                    .addContent(Spacer.Builder().setHeight(dp(10f)).build())
                    .addContent(start)
                    .build()
            )
            .build()
    }
}
