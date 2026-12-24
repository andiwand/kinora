package at.stefl.kinora.shared

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withScale
import androidx.core.graphics.withTranslation
import at.stefl.kinora.core.Daylight
import at.stefl.kinora.core.moonPhase
import java.time.Instant
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** The colours of one time of the day, the same as on the watch face. */
private class Light(
    /** At the top, then at [SKY_STOPS]. */
    val sky: IntArray,
    val water: IntArray,
    val far: IntArray,
    val middle: IntArray,
    val shore: Int,
    /** On the mountains, over the water, and on it. */
    val lit: Int,
    val mist: Int,
    val ripples: Int,
) {
    /** This one with a [part] of another over it. */
    fun with(other: Light, part: Float): Light {
        fun mix(a: Int, b: Int) = ColorUtils.blendARGB(a, b, part.coerceIn(0f, 1f))
        fun mix(a: IntArray, b: IntArray) = IntArray(a.size) { mix(a[it], b[it]) }
        return Light(
            mix(sky, other.sky),
            mix(water, other.water),
            mix(far, other.far),
            mix(middle, other.middle),
            mix(shore, other.shore),
            mix(lit, other.lit),
            mix(mist, other.mist),
            mix(ripples, other.ripples),
        )
    }

    companion object {
        val NIGHT =
            Light(
                colours(0x03080A, 0x091A20, 0x112F38, 0x17424D),
                colours(0x1C4C56, 0x17424B, 0x0D2D34, 0x051519),
                colours(0x1D4049, 0x234E57),
                colours(0x143239, 0x193D45),
                colour(0x0A2127),
                alpha(0xA9C9D2, 0.14f),
                alpha(0x3E7680, 0.3f),
                alpha(0xA9C9D2, 0.22f),
            )
        val DAY =
            Light(
                colours(0x0E3F4B, 0x1C616D, 0x428E9C, 0xA9D8D0),
                colours(0x4C9AA0, 0x387E86, 0x1A535D, 0x08222A),
                colours(0x5F9FA8, 0x86BDBE),
                colours(0x2F7681, 0x3F8890),
                colour(0x14474F),
                alpha(0xD8EEEA, 0.3f),
                alpha(0xBFE0DA, 0.45f),
                alpha(0xD8EEEA, 0.28f),
            )
        val DAWN = warm(colours(0x10283A, 0x35566A, 0xA27F80, 0xFFC58C))
        val DUSK = warm(colours(0x0D1E2C, 0x2B4354, 0x8A6060, 0xF79A58))

        private fun warm(sky: IntArray) =
            Light(
                sky,
                colours(0xB07E60, 0x4B5F63, 0x153B43, 0x071C21),
                colours(0x6F6670, 0xC08A6C),
                colours(0x3D4F58, 0x6B625F),
                colour(0x152F36),
                alpha(0xFFD0A0, 0.42f),
                alpha(0xFFC48A, 0.5f),
                alpha(0xFFD9AE, 0.4f),
            )

        /** How much of the day there is, from 0 to 1. */
        fun up(hour: Float, day: Daylight): Float =
            (hour - day.rise.toFloat() + 0.1f).coerceIn(0f, 1f) *
                (day.set.toFloat() - hour + 0.1f).coerceIn(0f, 1f)

        fun at(hour: Float, day: Daylight): Light {
            val rise = day.rise.toFloat()
            val set = day.set.toFloat()
            return NIGHT.with(DAY, up(hour, day))
                .with(DAWN, 1 - abs(hour - rise) / 1.3f)
                .with(DUSK, 1 - abs(hour - set) / 1.3f)
        }
    }
}

private val SKY_STOPS = floatArrayOf(0f, 0.45f, 0.77f, 1f)
private val WATER_STOPS = floatArrayOf(0f, 0.13f, 0.4f, 1f)

/** Text over the sky. It is dark enough for this at every hour. */
val SKY_INK = Color(0xFFE6F0EE)

/** Under a gradient, which would else take over the strength of the last colour. */
private const val OPAQUE = 0xFF000000.toInt()

private fun colour(rgb: Int) = 0xFF000000.toInt() or rgb

private fun colours(vararg rgb: Int) = IntArray(rgb.size) { colour(rgb[it]) }

private fun alpha(colour: Int, part: Float) =
    ((part * 255).toInt().coerceIn(0, 255) shl 24) or (colour and 0xFFFFFF)

/**
 * The lake of the watch face: the sun and the moon stand where they are at this hour, and the moon
 * has its real phase.
 *
 * All lengths are parts of the width, so that one shore fits the phone and the watch.
 */
data class Shore(
    /** The hour with its fraction. */
    val hour: Float,
    val day: Daylight,
    /** From 0, the new moon, over 0.5, the full one, to 1. */
    val moon: Float,
    /** Where the water starts, from the top. */
    val horizon: Float,
    /** What the water fades to at the bottom. */
    val floor: Int? = null,
    /** How large the land is. Above 1 its right end is cut off. */
    val zoom: Float = 1f,
    /** Where the sun or moon stands, for places where text would meet it. */
    val bodyX: Float? = null,
) {
    /** The colour at the upper edge. */
    val top: Int
        get() = Light.at(hour, day).sky[0]

    fun draw(canvas: Canvas, width: Float, height: Float) {
        // In the north a summer evening can end after midnight: 0:10 is 24:10 of the day before.
        val hour = if (hour + 24 <= day.set) hour + 24 else hour
        val light = Light.at(hour, day)
        val line = horizon * width
        val unit = width / Land.WIDTH * zoom
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun gradient(from: Float, to: Float, colours: IntArray, stops: FloatArray? = null) {
            paint.color = OPAQUE
            paint.shader = LinearGradient(0f, from, 0f, to, colours, stops, Shader.TileMode.CLAMP)
        }

        gradient(0f, line, light.sky, SKY_STOPS)
        canvas.drawRect(0f, 0f, width, line + 1, paint)
        paint.shader = null

        val rise = day.rise.toFloat()
        val set = day.set.toFloat()
        val sun = hour in rise..set
        val dark = 1 - Light.up(hour, day)
        for ((x, y, size, strength) in Land.stars) {
            // On the phone the first words of the page stand there.
            if (zoom > 1 && x < 300 && y < 215) continue
            paint.color = alpha(0xE9EFF2, strength * dark)
            canvas.drawCircle(x / Land.WIDTH * width, y / Land.WATER * line, size * unit, paint)
        }

        val part =
            if (sun) (hour - rise) / (set - rise).coerceAtLeast(0.01f)
            else (if (hour > set) hour - set else hour + 24 - set) / (24 - set + rise)
        val x = bodyX?.let { it * width } ?: ((55 + 340 * part) / Land.WIDTH * width)
        val climb = sin(PI.toFloat() * part.coerceIn(0.001f, 0.999f)).pow(0.6f)
        val y = line + (6 - 54 * climb) * unit
        if (sun) sun(canvas, paint, x, y, unit) else moon(canvas, paint, x, y, unit)

        canvas.withTranslation(0f, line) {
            scale(unit, unit)
            translate(0f, -Land.WATER)
            land(this, paint, light)
        }

        val water = light.water.copyOf()
        if (floor != null) water[water.lastIndex] = floor
        gradient(line, height, water, WATER_STOPS)
        canvas.drawRect(0f, line, width, height, paint)
        paint.shader = null

        canvas.withTranslation(0f, line) {
            clipRect(0f, 0f, width, height - line)
            scale(unit, unit)
            translate(0f, -Land.WATER)
            mirrored(this, paint, light)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 1.3f
            paint.color = light.ripples
            drawPath(Land.ripples, paint)
            for ((i, half) in floatArrayOf(22f, 17f, 13f, 10f, 6f).withIndex()) {
                val strength = floatArrayOf(0.85f, 0.6f, 0.42f, 0.26f, 0.14f)[i]
                paint.color = alpha(0xFFE3BC, strength * if (sun) 0.9f else 0.4f)
                paint.strokeWidth = 2.2f - 0.2f * i
                val at = Land.WATER + 6 + 7 * i
                drawLine(x / unit - half, at, x / unit + half, at, paint)
            }
            paint.style = Paint.Style.FILL
        }
    }

    private fun land(canvas: Canvas, paint: Paint, light: Light) {
        fun fill(path: Path, top: Float, colours: IntArray) {
            paint.color = OPAQUE
            paint.shader =
                LinearGradient(0f, top, 0f, Land.WATER, colours, null, Shader.TileMode.CLAMP)
            canvas.drawPath(path, paint)
            paint.shader = null
        }
        fill(Land.far, 209f, light.far)
        paint.color = light.lit
        canvas.drawPath(Land.lit, paint)
        paint.color = OPAQUE
        paint.shader =
            LinearGradient(
                0f,
                238f,
                0f,
                Land.WATER,
                light.mist and 0xFFFFFF,
                light.mist,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(0f, 238f, Land.WIDTH, Land.WATER, paint)
        fill(Land.middle, 237f, light.middle)
        paint.color = light.shore
        canvas.drawPath(Land.shore, paint)
        canvas.drawPath(Land.trees, paint)
    }

    /** The land once more, flatter and upside down in the water. It fades towards us. */
    private fun mirrored(canvas: Canvas, paint: Paint, light: Light) {
        canvas.withScale(1f, -0.75f, 0f, Land.WATER) {
            fun fill(path: Path, colour: Int) {
                paint.color = OPAQUE
                paint.shader =
                    LinearGradient(
                        0f,
                        Land.WATER - 62,
                        0f,
                        Land.WATER,
                        alpha(colour, 0f),
                        alpha(colour, 0.42f),
                        Shader.TileMode.CLAMP,
                    )
                drawPath(path, paint)
                paint.shader = null
            }
            fill(Land.far, light.far[0])
            fill(Land.middle, light.middle[0])
            fill(Land.shore, light.shore)
            fill(Land.trees, light.shore)
        }
    }

    private fun glow(canvas: Canvas, paint: Paint, x: Float, y: Float, r: Float, colour: Int) {
        paint.color = OPAQUE
        paint.shader =
            RadialGradient(
                x,
                y,
                r,
                intArrayOf(colour, colour and 0xFFFFFF),
                floatArrayOf(0.2f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(x, y, r, paint)
        paint.shader = null
    }

    private fun sun(canvas: Canvas, paint: Paint, x: Float, y: Float, unit: Float) {
        glow(canvas, paint, x, y, 58 * unit, alpha(0xFFC27A, 0.55f))
        paint.color = colour(0xFFD08A)
        canvas.drawCircle(x, y, 15 * unit, paint)
    }

    private fun moon(canvas: Canvas, paint: Paint, x: Float, y: Float, unit: Float) {
        val r = 14 * unit
        val turn = cos(2 * PI.toFloat() * moon)
        glow(canvas, paint, x, y, 52 * unit, alpha(0xDCEBF2, 0.06f + 0.12f * (1 - turn)))
        paint.color = colour(0x31525C)
        canvas.drawCircle(x, y, r, paint)
        paint.color = colour(0xEEF3F2)
        // The lit half, then back along the edge of the shadow. After the full moon the other side.
        val lit =
            Path().apply {
                arcTo(-r, -r, r, r, -90f, 180f, true)
                val edge = (abs(turn) * r).coerceAtLeast(0.01f)
                arcTo(-edge, -r, edge, r, 90f, if (turn > 0) -180f else 180f, false)
                close()
            }
        canvas.withTranslation(x, y) {
            if (moon > 0.5f) scale(-1f, 1f)
            drawPath(lit, paint)
        }
    }
}

/** The lake in the middle of any night, wherever we are. */
@Composable
fun nightShore(horizon: Float, bodyX: Float, floor: Int? = null, zoom: Float = 1f): Shore =
    remember(horizon, floor, zoom, bodyX) {
        val moon = moonPhase(Instant.now()).toFloat()
        Shore(0f, Daylight(6.0, 18.0), moon, horizon, floor, zoom, bodyX)
    }

/** The lake at this [hour] of today. */
@Composable
fun shoreAt(
    hour: Float,
    horizon: Float,
    floor: Int? = null,
    zoom: Float = 1f,
    bodyX: Float? = null,
): Shore {
    val context = LocalContext.current
    return remember(hour, horizon, floor, zoom, bodyX) {
        val moon = moonPhase(Instant.now()).toFloat()
        Shore(hour, Around.of(context).daylight(), moon, horizon, floor, zoom, bodyX)
    }
}

/** A smooth line through all points (Catmull-Rom). */
fun curve(points: List<Pair<Float, Float>>, closed: Boolean = false): Path {
    val path = Path()
    val n = points.size
    if (n == 0) return path
    fun p(i: Int) = if (closed) points[(i + n) % n] else points[i.coerceIn(0, n - 1)]
    path.moveTo(points[0].first, points[0].second)
    for (i in 0 until if (closed) n else n - 1) {
        val a = p(i - 1)
        val b = p(i)
        val c = p(i + 1)
        val d = p(i + 2)
        path.cubicTo(
            b.first + (c.first - a.first) / 6,
            b.second + (c.second - a.second) / 6,
            c.first - (d.first - b.first) / 6,
            c.second - (d.second - b.second) / 6,
            c.first,
            c.second,
        )
    }
    return path
}

/**
 * The water of the live screen: it rises with the heart rate. [level] is 0 to 1 from the bottom.
 */
fun drawWater(canvas: Canvas, width: Float, height: Float, level: Float, phase: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val top = height * (1 - level)
    val unit = width / 300
    for (layer in 0..1) {
        val points =
            (0..12).map { i ->
                val t = i / 12f
                val turn =
                    t * 6.283f * 1.3f + phase * 6.283f * (if (layer == 0) 1 else -1) + layer * 2f
                t * width to top + (layer * 20 + 9 * sin(turn) + 4 * cos(turn * 2)) * unit
            }
        val path = curve(points)
        path.lineTo(width, height)
        path.lineTo(0f, height)
        path.close()
        if (layer == 0) paint.color = colour(0x1C5A62)
        else
            paint.shader =
                LinearGradient(
                    0f,
                    top,
                    0f,
                    height,
                    colours(0x2F8286, 0x0F3F48),
                    null,
                    Shader.TileMode.CLAMP,
                )
        canvas.drawPath(path, paint)
    }
}

@Composable
fun ShoreView(shore: Shore, modifier: Modifier = Modifier) {
    ComposeCanvas(modifier) {
        drawIntoCanvas { shore.draw(it.nativeCanvas, size.width, size.height) }
    }
}
