package at.stefl.kinora.wear

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.provider.AlarmClock
import android.text.format.DateFormat
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeRange
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Daylight
import at.stefl.kinora.core.Moon
import at.stefl.kinora.shared.Around
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.first

/** What a watch face can show from Kinora. */
object Sources {
    fun refresh(context: Context) {
        for (source in
            listOf(
                CaloriesSource::class.java,
                FloorsSource::class.java,
                SleepSource::class.java,
                AlarmSource::class.java,
                SunSource::class.java,
                LinkSource::class.java,
            )) request(context, source)
        TileService.getUpdater(context).requestUpdate(TodayTile::class.java)
    }

    /** Another alarm or another place. */
    fun refreshAround(context: Context) {
        request(context, AlarmSource::class.java)
        request(context, SunSource::class.java)
    }

    fun refreshLinks(context: Context) = request(context, LinkSource::class.java)

    private fun request(context: Context, source: Class<*>) =
        ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, source))
            .requestUpdateAll()

    fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
}

abstract class TextSource(
    private val icon: Int,
    private val label: Int,
    private val example: String,
) : SuspendingComplicationDataSourceService() {
    abstract fun value(day: DayResult): String

    /** What a tap opens. */
    open fun tap(): PendingIntent = Sources.open(this)

    open suspend fun now(): String = value(Library.of(this).day(LocalDate.now()))

    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, example)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        data(request.complicationType, now())

    private fun data(type: ComplicationType, text: String) =
        if (type != ComplicationType.SHORT_TEXT) null
        else
            ShortTextComplicationData.Builder(
                    PlainComplicationText.Builder(text).build(),
                    PlainComplicationText.Builder(getString(label) + ": " + text).build(),
                )
                .setMonochromaticImage(
                    MonochromaticImage.Builder(Icon.createWithResource(this, icon)).build()
                )
                .setTapAction(tap())
                .build()
}

class CaloriesSource :
    TextSource(R.drawable.ic_calories, R.string.source_calories, Format.count(2184)) {
    override fun value(day: DayResult) = Format.orNone(day.energy)
}

class FloorsSource : TextSource(R.drawable.ic_floors, R.string.source_floors, "12") {
    override fun value(day: DayResult) = if (day.measured) "${day.floors}" else Format.NONE
}

/** How long the last night was. */
class SleepSource : TextSource(R.drawable.ic_sleep, R.string.source_sleep, "7:24") {
    override fun value(day: DayResult) = Format.NONE

    override suspend fun now(): String {
        val today = LocalDate.now().toEpochDay()
        // An older one is not last night.
        val night = Library.of(this).store.watchNights(1).first().firstOrNull { it.day == today }
        val (h, m) = Format.hours(night?.toNight()?.asleep ?: return Format.NONE)
        return "$h:" + "$m".padStart(2, '0')
    }

    override fun tap(): PendingIntent =
        PendingIntent.getActivity(
            this,
            5,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.PAGE, MainActivity.PAGE_NIGHT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/**
 * The heart rate of the strap, or nothing: then the face shows the one the watch measures. See
 * spec/watchface.md.
 */
class StrapSource : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, 64)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        StrapFace.rate?.let { data(request.complicationType, it) } ?: NoDataComplicationData()

    private fun data(type: ComplicationType, rate: Int): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        return ShortTextComplicationData.Builder(
                PlainComplicationText.Builder("$rate").build(),
                PlainComplicationText.Builder(getString(R.string.source_strap) + ": $rate").build(),
            )
            .setMonochromaticImage(
                MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_strap))
                    .build()
            )
            .setTapAction(Sources.open(this))
            // If the app dies, an old heart rate must not stay.
            .setValidTimeRange(TimeRange.before(Instant.now().plusMillis(StrapFace.VALID_MS)))
            .build()
    }
}

/**
 * When the sun rises and sets, and how full the moon is, as one number between the two. The face
 * draws the sky from that by itself, minute by minute. See spec/watchface.md.
 */
class SunSource : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, Daylight(6.5, 19.0), Moon(0.4, 22.35, 6.0))

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        data(request.complicationType, Around.of(this).daylight(), Around.of(this).moon())

    private fun data(type: ComplicationType, light: Daylight, moon: Moon): ComplicationData? {
        if (type != ComplicationType.RANGED_VALUE) return null
        val rise = light.rise.toFloat()
        // Without a day the two would be the same, which isn't allowed.
        val set = maxOf(light.set.toFloat(), rise + 0.01f)
        // One number says two things: the whole steps are the phase, and what is left of a step is
        // for how long the moon is up.
        val step = (moon.phase * MOON_STEPS).toInt().coerceIn(0, MOON_STEPS - 1)
        val up = (moon.half / 12).coerceIn(0.02, 0.98)
        val value = rise + (set - rise) * ((step + up) / MOON_STEPS).toFloat()
        val text = PlainComplicationText.Builder(getString(R.string.source_sun)).build()
        return RangedValueComplicationData.Builder(value.coerceIn(rise, set), rise, set, text)
            .setText(text)
            .build()
    }

    private companion object {
        /** The same in watchface.xml. */
        const val MOON_STEPS = 120
    }
}

/** The next alarm of the watch or the phone. When none rings within a day, the floors. */
class AlarmSource : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, R.drawable.ic_alarm, R.string.source_alarm, "6:30", null, alarms())

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val type = request.complicationType
        val alarm = Around.of(this).nextAlarm()
        if (alarm == null) {
            val day = Library.of(this).day(LocalDate.now())
            val floors = if (day.measured) "${day.floors}" else Format.NONE
            return data(
                type,
                R.drawable.ic_floors,
                R.string.source_floors,
                floors,
                null,
                Sources.open(this),
            )
        }
        val pattern = if (DateFormat.is24HourFormat(this)) "H:mm" else "h:mm"
        val at = Instant.ofEpochMilli(alarm)
        val text = DateTimeFormatter.ofPattern(pattern).format(at.atZone(ZoneId.systemDefault()))
        return data(type, R.drawable.ic_alarm, R.string.source_alarm, text, at, alarms())
    }

    private fun alarms(): PendingIntent =
        PendingIntent.getActivity(
            this,
            1,
            Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun data(
        type: ComplicationType,
        icon: Int,
        label: Int,
        text: String,
        until: Instant?,
        tap: PendingIntent,
    ): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        val builder =
            ShortTextComplicationData.Builder(
                    PlainComplicationText.Builder(text).build(),
                    PlainComplicationText.Builder(getString(label) + ": " + text).build(),
                )
                .setMonochromaticImage(
                    MonochromaticImage.Builder(Icon.createWithResource(this, icon)).build()
                )
                .setTapAction(tap)
        if (until != null) builder.setValidTimeRange(TimeRange.before(until))
        return builder.build()
    }
}

/** An alarm of the watch was set, changed or has rung. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            Sources.refreshAround(context)
    }
}
