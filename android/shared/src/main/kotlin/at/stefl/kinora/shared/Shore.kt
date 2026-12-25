package at.stefl.kinora.shared

import android.graphics.BlendMode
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
import at.stefl.kinora.core.Moon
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
    /** The range far behind. */
    val peaks: IntArray,
    val far: IntArray,
    val middle: IntArray,
    val shore: Int,
    /** On the mountains, over the water, and on it. */
    val lit: Int,
    val mist: Int,
    val ripples: Int,
    val snow: Int,
    val clouds: Int,
    /** The light in the hut, and the birds of the day. */
    val lamp: Int,
    val birds: Int,
) {
    /** This one with a [part] of another over it. */
    fun with(other: Light, part: Float): Light {
        fun mix(a: Int, b: Int) = ColorUtils.blendARGB(a, b, part.coerceIn(0f, 1f))
        fun mix(a: IntArray, b: IntArray) = IntArray(a.size) { mix(a[it], b[it]) }
        return Light(
            mix(sky, other.sky),
            mix(water, other.water),
            mix(peaks, other.peaks),
            mix(far, other.far),
            mix(middle, other.middle),
            mix(shore, other.shore),
            mix(lit, other.lit),
            mix(mist, other.mist),
            mix(ripples, other.ripples),
            mix(snow, other.snow),
            mix(clouds, other.clouds),
            mix(lamp, other.lamp),
            mix(birds, other.birds),
        )
    }

    companion object {
        val NIGHT =
            Light(
                colours(0x03080A, 0x091A20, 0x112F38, 0x17424D),
                colours(0x1C4C56, 0x17424B, 0x0D2D34, 0x051519),
                colours(0x1A3B45, 0x1F4751),
                colours(0x1D4049, 0x234E57),
                colours(0x143239, 0x193D45),
                colour(0x0A2127),
                alpha(0xA9C9D2, 0.14f),
                alpha(0x3E7680, 0.3f),
                alpha(0xA9C9D2, 0.22f),
                alpha(0xBBD6DE, 0.2f),
                alpha(0x7FA6B2, 0.13f),
                alpha(LAMP, 1f),
                alpha(BIRDS, 0f),
            )
        val DAY =
            Light(
                colours(0x0E3F4B, 0x1C616D, 0x428E9C, 0xA9D8D0),
                colours(0x4C9AA0, 0x387E86, 0x1A535D, 0x08222A),
                colours(0x7FB6BD, 0xA2CFCB),
                colours(0x5F9FA8, 0x86BDBE),
                colours(0x2F7681, 0x3F8890),
                colour(0x14474F),
                alpha(0xD8EEEA, 0.3f),
                alpha(0xBFE0DA, 0.45f),
                alpha(0xD8EEEA, 0.28f),
                alpha(0xF6FCFB, 0.72f),
                alpha(0xF2FAF8, 0.4f),
                alpha(LAMP, 0f),
                alpha(BIRDS, 0.55f),
            )
        val DAWN = warm(colours(0x10283A, 0x35566A, 0xA27F80, 0xFFC58C))
        val DUSK = warm(colours(0x0D1E2C, 0x2B4354, 0x8A6060, 0xF79A58))

        private fun warm(sky: IntArray) =
            Light(
                sky,
                colours(0xB07E60, 0x4B5F63, 0x153B43, 0x071C21),
                colours(0x8E7678, 0xD49A78),
                colours(0x6F6670, 0xC08A6C),
                colours(0x3D4F58, 0x6B625F),
                colour(0x152F36),
                alpha(0xFFD0A0, 0.42f),
                alpha(0xFFC48A, 0.5f),
                alpha(0xFFD9AE, 0.4f),
                alpha(0xFFE4C8, 0.6f),
                alpha(0xFFBE92, 0.42f),
                alpha(LAMP, 0.9f),
                alpha(BIRDS, 0f),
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

private const val LAMP = 0xFFD38A
private const val BIRDS = 0x0E3F4B

/** Each layer of the shadow on the moon takes this much of the light. */
private const val SHADE = 0.36f

/** So far the moon is turned when it rises, and the other way when it sets, in degrees. */
private const val MOON_TILT = 40f

private fun colour(rgb: Int) = 0xFF000000.toInt() or rgb

/** How strong it is, from 0 to 1. */
private fun opacity(colour: Int) = (colour ushr 24) / 255f

private fun colours(vararg rgb: Int) = IntArray(rgb.size) { colour(rgb[it]) }

private fun alpha(colour: Int, part: Float) =
    ((part * 255).toInt().coerceIn(0, 255) shl 24) or (colour and 0xFFFFFF)

/**
 * The lake of the watch face, as assets/watchface/draw.py draws it: the sun and the moon stand
 * where they are at this hour, and the moon has its real phase.
 *
 * All lengths are parts of the width, so that one shore fits the phone and the watch.
 */
data class Shore(
    /** The hour with its fraction. */
    val hour: Float,
    val day: Daylight,
    val moon: Moon,
    /** Where the water starts, from the top. */
    val horizon: Float,
    /** What the water fades to at the bottom. */
    val floor: Int? = null,
    /** How large the land is. Above 1 its right end is cut off. */
    val zoom: Float = 1f,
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
        canvas.withScale(width / Land.WIDTH, line / Land.WATER) {
            for ((x, y, wide, high, strength) in Land.milkyWay) soft(
                this,
                paint,
                x,
                y,
                wide,
                high,
                alpha(0xBFD9E2, 0.07f * strength * dark),
                Land.MILKY_TURN,
            )
        }
        for ((x, y, size, strength) in Land.stars) {
            // On the phone the first words of the page stand there.
            if (zoom > 1 && x < 300 && y < 215) continue
            paint.color = alpha(0xE9EFF2, strength * dark)
            canvas.drawCircle(x / Land.WIDTH * width, y / Land.WATER * line, size * unit, paint)
        }

        // Where something stands that is a part of its way over the sky.
        fun across(part: Float) = (55 + 340 * part) / Land.WIDTH * width
        fun above(part: Float) =
            line + (6 - 54 * sin(PI.toFloat() * part.coerceIn(0.001f, 0.999f)).pow(0.3f)) * unit

        val moonWay = moon.way(hour.toDouble())?.toFloat()
        // By day the thinnest moons are lost in the light of the sun.
        if (moonWay != null && (!sun || moon.phase in 0.04..0.96))
            moon(canvas, paint, across(moonWay), above(moonWay), unit, moonWay, dark)
        val sunWay = (hour - rise) / (set - rise).coerceAtLeast(0.01f)
        if (sun) sun(canvas, paint, across(sunWay), above(sunWay), unit)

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
            val shining = if (sun) sunWay else moonWay
            if (shining != null) {
                val x = across(shining) / unit
                val bright = if (sun) 0.9f else 0.45f * lit
                for ((i, half) in floatArrayOf(22f, 17f, 13f, 10f, 6f).withIndex()) {
                    val strength = floatArrayOf(0.85f, 0.6f, 0.42f, 0.26f, 0.14f)[i]
                    paint.color = alpha(if (sun) 0xFFE3BC else 0xE3EDF0, strength * bright)
                    paint.strokeWidth = 2.2f - 0.2f * i
                    val at = Land.WATER + 6 + 7 * i
                    drawLine(x - half, at, x + half, at, paint)
                }
            }
            onWater(this, paint, light)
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
        fill(Land.peaks, 199f, light.peaks)
        paint.color = alpha(light.snow, opacity(light.snow) * 0.8f)
        canvas.drawPath(Land.snowPeaks, paint)
        for ((x, y, wide, high, strength) in Land.clouds) soft(
            canvas,
            paint,
            x,
            y,
            wide,
            high,
            alpha(light.clouds, opacity(light.clouds) * strength),
        )
        fill(Land.far, 209f, light.far)
        paint.color = light.lit
        canvas.drawPath(Land.lit, paint)
        paint.color = light.snow
        canvas.drawPath(Land.snowFar, paint)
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
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 1f
        paint.color = light.birds
        canvas.drawPath(Land.birds, paint)
        paint.style = Paint.Style.FILL
        soft(canvas, paint, 297f, 259.2f, 15f, 11f, alpha(0xFFC46B, 0.5f * opacity(light.lamp)))
        paint.color = light.lamp
        canvas.drawPath(Land.window, paint)
    }

    /** The jetty and the boat, and the light of the hut on the water. */
    private fun onWater(canvas: Canvas, paint: Paint, light: Light) {
        val lamp = opacity(light.lamp)
        paint.color = light.shore
        paint.strokeWidth = 1.2f
        canvas.drawPath(Land.jetty, paint)
        paint.strokeWidth = 1.3f
        for ((i, half) in floatArrayOf(3.2f, 2.6f, 3.4f, 1.8f).withIndex()) {
            paint.color = alpha(0xFFC46B, (0.6f - 0.13f * i) * lamp)
            val y = Land.WATER + 4.5f + 4 * i
            canvas.drawLine(297 - half, y, 297 + half, y, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = light.shore
        canvas.drawPath(Land.boat, paint)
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
        }
    }

    /** An ellipse, strongest in the middle and nothing at its edge. */
    private fun soft(
        canvas: Canvas,
        paint: Paint,
        x: Float,
        y: Float,
        wide: Float,
        high: Float,
        colour: Int,
        turn: Float = 0f,
    ) {
        val strength = opacity(colour)
        if (strength == 0f) return
        paint.color = OPAQUE
        paint.shader =
            RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(colour, alpha(colour, strength * 0.55f), alpha(colour, 0f)),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.withTranslation(x, y) {
            rotate(turn)
            scale(wide, high)
            drawCircle(0f, 0f, 1f, paint)
        }
        paint.shader = null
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

    /** How much of the moon the sun lights, from 0 to 1. */
    private val lit: Float
        get() = (1 - cos(2 * PI.toFloat() * moon.phase.toFloat())) / 2

    /**
     * The moon with its seas as the north sees it, turned by where it is on its [way]. Its dark
     * part lets the sky through, and shines a little in the light of the earth.
     */
    private fun moon(
        canvas: Canvas,
        paint: Paint,
        x: Float,
        y: Float,
        unit: Float,
        way: Float,
        dark: Float,
    ) {
        val strength = 0.5f + 0.5f * dark
        soft(
            canvas,
            paint,
            x,
            y,
            58 * unit,
            58 * unit,
            alpha(0xDCEBF2, (0.06f + 0.32f * lit) * strength),
        )
        canvas.withTranslation(x, y) {
            rotate((way - 0.5f) * 2 * MOON_TILT)
            scale(17 * unit, 17 * unit)
            paint.color = alpha(0x4A6E79, 0.16f * strength)
            drawCircle(0f, 0f, 1f, paint)
            paint.color = OPAQUE
            // Its own layer, so that the shadow takes the light away and not the sky.
            saveLayerAlpha(-1.1f, -1.1f, 1.1f, 1.1f, (255 * strength).toInt())
            clipPath(Path().apply { addCircle(0f, 0f, 1f, Path.Direction.CW) })
            paint.shader =
                RadialGradient(
                    0f,
                    0f,
                    1f,
                    colours(0xF4F5EF, 0xD3DBDA),
                    floatArrayOf(0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            drawCircle(0f, 0f, 1f, paint)
            paint.shader = null
            for ((i, sea) in Land.seas.withIndex()) {
                val (seaX, seaY, wide, high, deep) = sea
                val crater = i == Land.seas.lastIndex
                val colour =
                    if (crater) alpha(0xFFFFFF, 0.9f * deep) else alpha(0x8FA3A8, 0.95f * deep)
                soft(this, paint, seaX, seaY, wide, high, colour)
            }
            shadow(this, paint)
            restore()
        }
    }

    /** Takes the light from the dark part, in layers: the light doesn't end at a line. */
    private fun shadow(canvas: Canvas, paint: Paint) {
        val turn = cos(2 * PI.toFloat() * moon.phase.toFloat())
        val round = abs(sin(2 * PI.toFloat() * moon.phase.toFloat()))
        paint.blendMode = BlendMode.DST_OUT
        paint.color = alpha(0, SHADE)
        // While it grows its left side is dark, and then the right one.
        if (moon.phase > 0.5) canvas.scale(-1f, 1f)
        for (i in 0 until 6) {
            val edge = (turn + (i - 2.5f) * 0.045f * round).coerceIn(-1f, 1f)
            if (edge < -0.999f) continue
            val half = abs(edge).coerceAtLeast(0.001f)
            val path = Path()
            path.arcTo(-1f, -1f, 1f, 1f, -90f, -180f, true)
            path.arcTo(-half, -1f, half, 1f, 90f, if (edge > 0) -180f else 180f, false)
            path.close()
            canvas.drawPath(path, paint)
        }
        paint.blendMode = null
    }
}

/** The lake in the middle of any night, wherever we are, with the moon of today on its [way]. */
@Composable
fun nightShore(horizon: Float, way: Float, floor: Int? = null, zoom: Float = 1f): Shore =
    remember(horizon, floor, zoom, way) {
        val moon = Moon(moonPhase(Instant.now()), 6.0 - 12 * way, 6.0)
        Shore(0f, Daylight(6.0, 18.0), moon, horizon, floor, zoom)
    }

/** The lake at this [hour] of today. */
@Composable
fun shoreAt(hour: Float, horizon: Float, floor: Int? = null, zoom: Float = 1f): Shore {
    val context = LocalContext.current
    return remember(hour, horizon, floor, zoom) {
        val around = Around.of(context)
        Shore(hour, around.daylight(), around.moon(), horizon, floor, zoom)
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
