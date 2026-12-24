package at.stefl.kinora.wear

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.Icon
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.data.TimeRange
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Shore
import at.stefl.kinora.shared.Sky
import at.stefl.kinora.shared.StrapLink
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a watch face can show from Kinora. */
object Sources {
    fun refresh(context: Context) {
        for (source in
            listOf(
                CaloriesSource::class.java,
                FloorsSource::class.java,
                HillsSource::class.java,
            )) ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, source))
            .requestUpdateAll()
        TileService.getUpdater(context).requestUpdate(TodayTile::class.java)
    }

    fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

    /** A day like any other, for the lists where one chooses a source. */
    val EXAMPLE =
        listOf(0, 0, 0, 0, 0, 0, 180, 3400, 640, 210, 320, 160, 1240, 380, 190, 270, 240, 980, 476)
}

abstract class TextSource(
    private val icon: Int,
    private val label: Int,
    private val example: String,
) : SuspendingComplicationDataSourceService() {
    abstract fun value(day: DayResult): String

    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, example)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        data(request.complicationType, value(Library.of(this).day(LocalDate.now())))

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
                .setTapAction(Sources.open(this))
                .build()
}

class CaloriesSource :
    TextSource(R.drawable.ic_calories, R.string.source_calories, Format.count(2184)) {
    override fun value(day: DayResult) = Format.orNone(day.energy)
}

class FloorsSource : TextSource(R.drawable.ic_floors, R.string.source_floors, "12") {
    override fun value(day: DayResult) = if (day.measured) "${day.floors}" else Format.NONE
}

/**
 * The heart rate of the strap, or nothing: then the face shows the one the watch measures. See
 * spec/watchface.md.
 */
class StrapSource : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, 64)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        StrapLink.now.value.rate?.let { data(request.complicationType, it) }
            ?: NoDataComplicationData()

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
            .setValidTimeRange(TimeRange.before(Instant.now().plusSeconds(180)))
            .build()
    }
}

/** The hills of the day as a picture, for the horizon of the watch face. See spec/watchface.md. */
class HillsSource : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, Sources.EXAMPLE, 18.7f)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val now = LocalTime.now()
        val day = Library.of(this).day(LocalDate.now())
        return withContext(Dispatchers.Default) {
            data(request.complicationType, day.stepsByHour, now.hour + now.minute / 60f)
        }
    }

    private fun data(type: ComplicationType, steps: List<Int>, now: Float): ComplicationData? {
        if (type != ComplicationType.SMALL_IMAGE) return null
        val hills = Shore(Sky.NIGHT, steps, now, 0.5f, HEIGHT).hills(SIZE.toFloat())
        return SmallImageComplicationData.Builder(
                SmallImage.Builder(icon { land(hills) }, SmallImageType.PHOTO)
                    .setAmbientImage(icon { line(hills) })
                    .build(),
                PlainComplicationText.Builder(getString(R.string.source_hills)).build(),
            )
            .setTapAction(Sources.open(this))
            .build()
    }

    // A square, because a face may cut any other shape. The horizon is in its middle.
    private fun icon(draw: Canvas.() -> Unit): Icon {
        val bitmap = createBitmap(SIZE, SIZE)
        Canvas(bitmap).draw()
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        return Icon.createWithData(bytes.toByteArray(), 0, bytes.size())
    }

    private fun Canvas.land(hills: Path) {
        val line = SIZE / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val top = line - HEIGHT * SIZE
        paint.shader =
            LinearGradient(0f, top, 0f, line, Sky.NIGHT.today, null, Shader.TileMode.CLAMP)
        val shape =
            Path(hills).apply {
                lineTo(SIZE.toFloat(), line)
                lineTo(0f, line)
                close()
            }
        drawPath(shape, paint)
        // Upside down in the water.
        paint.alpha = 66
        withSave {
            translate(0f, 2 * line)
            scale(1f, -1f)
            drawPath(shape, paint)
        }
    }

    /** Few lit pixels, while the watch rests. */
    private fun Canvas.line(hills: Path) {
        val line = SIZE / 2f
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        val lake = Sky.NIGHT.today[0]
        glow.shader =
            LinearGradient(
                0f,
                line - HEIGHT * SIZE,
                0f,
                line,
                (lake and 0xFFFFFF) or (110 shl 24),
                lake and 0xFFFFFF,
                Shader.TileMode.CLAMP,
            )
        drawPath(
            Path(hills).apply {
                lineTo(SIZE.toFloat(), line)
                lineTo(0f, line)
                close()
            },
            glow,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = SIZE / 180f
        paint.color = Sky.NIGHT.today[0]
        paint.alpha = 200
        drawPath(hills, paint)
    }

    private companion object {
        const val SIZE = 450
        const val HEIGHT = 0.125f
    }
}
