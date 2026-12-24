package at.stefl.kinora.shared

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.withClip
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class Sky(
    val sky: IntArray,
    val water: IntArray,
    val far: Int,
    val near: Int,
    val today: IntArray,
    val body: Int,
    val dark: Boolean,
) {
    DAWN(
        colours(0xF7F6F4, 0xFBE9E0, 0xF8CDB8),
        colours(0x7FB0B6, 0x3D828B),
        colour(0xD8E0E2),
        colour(0xA9C4C9),
        colours(0x5A9AA2, 0x2D6E78),
        colour(0xF3936C),
        false,
    ),
    DAY(
        colours(0xF3F8F8, 0xE6F2F3, 0xD9EBEA),
        colours(0x6FB0B3, 0x2F7F87),
        colour(0xCFE0E0),
        colour(0xA2C8C7),
        colours(0x3C8C8E, 0x1C626B),
        colour(0xF9BE6B),
        false,
    ),
    DUSK(
        colours(0xFBFCF8, 0xFDF3E2, 0xFBD9B2),
        colours(0x5DA3A4, 0x2A767D),
        colour(0xCFE2DC),
        colour(0x9CC5C0),
        colours(0x3C8C8E, 0x1C626B),
        colour(0xF6A85F),
        false,
    ),
    RAIN(
        colours(0x1A2B31, 0x32484F, 0x4A666C),
        colours(0x3E6B72, 0x17383F),
        colour(0x40595F),
        colour(0x355A61),
        colours(0x6AA3A6, 0x2B6168),
        colour(0x8FA7AB),
        true,
    ),
    NIGHT(
        colours(0x04090B, 0x0B1E22, 0x12333A),
        colours(0x1C525A, 0x071C21),
        colour(0x17383D),
        colour(0x1B4A50),
        colours(0x63B3B1, 0x256067),
        colour(0xF6A85F),
        true,
    ),
}

private fun colour(rgb: Int) = 0xFF000000.toInt() or rgb

private fun colours(vararg rgb: Int) = IntArray(rgb.size) { colour(rgb[it]) }

private fun alpha(colour: Int, part: Float) =
    ((part * 255).toInt().coerceIn(0, 255) shl 24) or (colour and 0xFFFFFF)

/**
 * The shore of the design. It is never decoration: the hills are the steps of each hour, the sun or
 * moon stands where the time is, and the sky is the weather.
 *
 * All lengths are parts of the width, so that one shore fits the phone, the watch and a picture.
 */
class Shore(
    val sky: Sky,
    /** Steps of each hour. */
    val steps: List<Int>,
    /** The hour with its fraction. */
    val now: Float,
    /** Where the water starts, from the top. */
    val horizon: Float,
    /** The height of the highest hill. */
    val height: Float,
    val moon: Boolean = false,
    val bodyX: Float = now / 24,
    val bodyY: Float = horizon - height * 0.64f,
    val bodySize: Float = height * 0.17f,
    /** What the water fades to at the bottom. */
    val floor: Int? = null,
    /** Reflections of the sun or moon, fewer where text follows closely. */
    val glints: Int = 5,
) {
    /** The line of today's hills, in the size of [width]. */
    fun hills(width: Float): Path {
        val base = horizon * width - 2 * width / 300
        val points = mutableListOf(0f to base)
        for (hour in 0 until 24) {
            val v = { h: Int -> if (h > now) 0 else steps.getOrElse(h) { 0 } }
            val soft = (v(hour) * 2 + v(hour - 1) + v(hour + 1)) / 4f
            // 3900 steps in an hour, a long run, reach the top.
            points +=
                (hour + 0.5f) / 24 * width to base - sqrt(min(1f, soft / 3900)) * height * width
        }
        points += width to base
        return curve(points)
    }

    private fun wave(width: Float, a: Float, b: Float, c: Float, lift: Float): Path {
        val base = horizon * width
        val points =
            (0..12).map { i ->
                val t = i / 12f
                val y =
                    lift + a * (0.5f + 0.5f * sin(t * b + c)) + a * 0.35f * sin(t * b * 2.3f + c)
                t * width to base - y * width
            }
        return curve(points).apply {
            lineTo(width, base)
            lineTo(0f, base)
            close()
        }
    }

    fun draw(canvas: Canvas, width: Float, height: Float) {
        val unit = width / 300
        val line = horizon * width
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun gradient(from: Float, to: Float, colours: IntArray, stops: FloatArray? = null) {
            paint.shader = LinearGradient(0f, from, 0f, to, colours, stops, Shader.TileMode.CLAMP)
        }

        gradient(0f, line, sky.sky)
        canvas.drawRect(0f, 0f, width, line + 1, paint)
        paint.shader = null

        val x = bodyX * width
        val y = bodyY * width
        val r = bodySize * width
        if (sky != Sky.RAIN || !moon) {
            val body = if (moon) colour(0xE9EFF2) else sky.body
            paint.color = alpha(body, if (moon) 0.08f else if (sky.dark) 0.12f else 0.2f)
            canvas.drawCircle(x, y, r * 2.2f, paint)
            paint.color = if (sky == Sky.RAIN) alpha(body, 0.35f) else body
            if (moon) {
                val crescent = Path().apply { addCircle(x, y, r, Path.Direction.CW) }
                val bite =
                    Path().apply {
                        addCircle(x + r * 0.45f, y - r * 0.2f, r * 0.86f, Path.Direction.CW)
                    }
                crescent.op(bite, Path.Op.DIFFERENCE)
                canvas.drawPath(crescent, paint)
            } else canvas.drawCircle(x, y, r, paint)
        }

        fun land(part: Float) {
            paint.shader = null
            paint.color = alpha(sky.far, part)
            canvas.drawPath(wave(width, this.height * 0.5f, 7f, 0.6f, this.height * 0.08f), paint)
            paint.color = alpha(sky.near, part)
            canvas.drawPath(wave(width, this.height * 0.32f, 10f, 2.4f, 0f), paint)
            gradient(line - this.height * width, line, IntArray(2) { alpha(sky.today[it], part) })
            canvas.drawPath(
                hills(width).apply {
                    lineTo(width, line)
                    lineTo(0f, line)
                    close()
                },
                paint,
            )
            paint.shader = null
        }
        land(1f)

        if (floor == null) gradient(line, height, sky.water)
        else gradient(line, height, sky.water + floor, floatArrayOf(0f, 0.38f, 1f))
        canvas.drawRect(0f, line, width, height, paint)
        paint.shader = null

        // The land once more, upside down in the water.
        canvas.withClip(0f, line, width, height) {
            translate(0f, 2 * line)
            scale(1f, -1f)
            land(0.26f)
        }

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        if (sky != Sky.RAIN) {
            for (i in 0 until glints) {
                val length = r * (1.7f - 0.12f * i) * if (i % 2 == 1) 0.7f else 1.1f
                val at = line + (6 + i * i * 1.1f) * unit
                paint.color = alpha(colour(if (moon) 0xDFE9F2 else 0xFFE0B4), 0.8f - i * 0.12f)
                paint.strokeWidth = (1 + i * 0.2f) * unit
                canvas.drawLine(x - length, at, x + length, at, paint)
            }
        } else {
            paint.color = alpha(colour(0xC9DDE0), 0.38f)
            paint.strokeWidth = unit
            for (i in 0 until 26) {
                val rx = (i * 61.8f % 300) * unit
                val ry = (i * 37.7f * unit) % line
                canvas.drawLine(rx, ry, rx - 3 * unit, ry + 10 * unit, paint)
            }
        }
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
    val remembered =
        remember(shore.sky, shore.steps, shore.now, shore.horizon, shore.floor) { shore }
    ComposeCanvas(modifier) {
        drawIntoCanvas { remembered.draw(it.nativeCanvas, size.width, size.height) }
    }
}
