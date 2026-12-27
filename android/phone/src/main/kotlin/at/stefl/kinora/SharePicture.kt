package at.stefl.kinora

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.Shore
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.ZONE_NAMES
import at.stefl.kinora.ui.Metric
import at.stefl.kinora.ui.metricsOf
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What can be told about a workout beside its name, distance, time and pace. */
enum class Detail(val title: Int, val usual: Boolean = false) {
    DATE(R.string.share_date, usual = true),
    PLACE(R.string.share_place),
    ROUTE(R.string.share_route, usual = true),
    CLIMBED(R.string.climbed_title, usual = true),
    // What says something about the body is only told when it was chosen.
    HEART(R.string.heart_rate),
    ENERGY(R.string.share_energy),
    CADENCE(R.string.cadence_title),
    FASTEST(R.string.share_fastest),
    KILOMETRES(R.string.kilometres),
    PACE_CURVE(R.string.share_pace_curve),
    HEART_CURVE(R.string.share_heart_curve),
    HEIGHT_CURVE(R.string.share_height_curve),
    ZONES(R.string.share_zones),
}

enum class Form(val title: Int, val height: Int) {
    TALL(R.string.share_tall, 1920),
    UPRIGHT(R.string.share_upright, 1350),
    SQUARE(R.string.share_square, 1080),
}

enum class Ground(val title: Int) {
    LAKE(R.string.share_lake),
    LIGHT(R.string.share_light),
    DARK(R.string.share_dark),
}

/** A workout as it is told to others: in a picture, or in words. */
class Telling(
    private val resources: Resources,
    private val row: WorkoutRow,
    private val result: WorkoutResult,
    private val title: String,
    private val date: String,
    /** The town and the weather, or empty. */
    private val place: String,
) {
    private fun curveOf(detail: Detail): Metric? =
        when (detail) {
            Detail.PACE_CURVE -> if (row.kind.onFoot) Metric.PACE else Metric.SPEED
            Detail.HEART_CURVE -> Metric.HEART
            Detail.HEIGHT_CURVE -> Metric.ELEVATION
            else -> null
        }?.takeIf { it in metrics }

    private val metrics = metricsOf(row, result)
    private val whole = result.splits.filter { it.distance >= 999 }
    private val stepsPerMinute =
        result.steps
            ?.takeIf { it > 0 && result.movingMs > 0 }
            ?.let { (it / (result.movingMs / 60_000.0)).roundToInt() }

    /** What this workout knows. Nothing else can be chosen. */
    val known: List<Detail> =
        Detail.entries.filter {
            when (it) {
                Detail.DATE -> true
                Detail.PLACE -> place.isNotEmpty()
                Detail.ROUTE -> result.track.size > 1
                Detail.CLIMBED -> row.climbed != null
                Detail.HEART -> row.heartRate != null
                Detail.ENERGY -> row.energy != null
                Detail.CADENCE -> stepsPerMinute != null
                Detail.FASTEST -> row.best1k != null
                Detail.KILOMETRES -> whole.size > 1
                Detail.PACE_CURVE,
                Detail.HEART_CURVE,
                Detail.HEIGHT_CURVE -> curveOf(it) != null
                Detail.ZONES -> result.zonesMs.sum() > 0
            }
        }

    private fun main(): List<Pair<String, String>> = buildList {
        if (row.metres > 0) add(Format.kilometres(row.metres) to resources.getString(R.string.km))
        add(Format.clock(row.movingMs) to resources.getString(R.string.moving))
        row.speed?.let {
            if (row.kind.onFoot) add(Format.pace(it) to resources.getString(R.string.per_km))
            else add(Format.speed(it) to resources.getString(R.string.kmh))
        }
    }

    private fun others(chosen: Set<Detail>): List<Pair<String, String>> = buildList {
        fun put(value: Any?, label: Int) {
            if (value != null) add("$value" to resources.getString(label))
        }
        if (Detail.CLIMBED in chosen)
            put(row.climbed?.let { "${it.roundToInt()} m" }, R.string.climbed)
        if (Detail.HEART in chosen) {
            put(row.heartRate, R.string.bpm_average)
            put(row.highestHeartRate, R.string.bpm_highest)
        }
        if (Detail.ENERGY in chosen) put(row.energy?.let(Format::orNone), R.string.kcal_estimated)
        if (Detail.CADENCE in chosen) put(stepsPerMinute, R.string.cadence)
        if (Detail.FASTEST in chosen) put(row.best1k?.let(Format::clock), R.string.fastest_km)
    }

    private fun zones(): List<Triple<Int, String, Long>> =
        result.zonesMs.mapIndexed { i, ms -> Triple(i, resources.getString(ZONE_NAMES[i]), ms) }

    private fun paceOf(secondsPerKilometre: Double) =
        if (row.kind.onFoot) Format.clock((secondsPerKilometre * 1000).toLong())
        else Format.speed(1000 / secondsPerKilometre)

    /** The same in words. A route and curves have none. */
    fun text(wanted: Set<Detail>): String {
        val chosen = wanted.intersect(known.toSet())
        return buildList {
                add(title)
                if (Detail.DATE in chosen) add(date)
                if (Detail.PLACE in chosen) add(place)
                add("")
                for ((value, label) in main() + others(chosen)) add("$value $label")
                if (Detail.KILOMETRES in chosen) {
                    add("")
                    add(kilometresTitle())
                    for (split in whole) add("${split.number}: ${paceOf(split.pace)}")
                }
                if (Detail.ZONES in chosen) {
                    add("")
                    add(resources.getString(R.string.time_in_zones))
                    for ((_, name, ms) in zones()) add("$name: ${Format.clock(ms)}")
                }
            }
            .joinToString("\n")
    }

    private fun kilometresTitle(): String {
        val unit = resources.getString(if (row.kind.onFoot) R.string.per_km else R.string.kmh)
        return "${resources.getString(R.string.kilometres)}, $unit"
    }

    /** A part of the picture: its height at the usual size of the letters, and how to draw it. */
    private class Block(val height: Float, val draw: (top: Float, unit: Float) -> Unit)

    class Picture(
        val bitmap: Bitmap,
        /** So much was chosen that the letters are small. */
        val crowded: Boolean,
    )

    /** [shore] is the lake at the hour of the workout, for a ground that has one. */
    fun picture(
        context: Context,
        wanted: Set<Detail>,
        form: Form,
        ground: Ground,
        shore: (horizon: Float) -> Shore,
    ): Picture {
        val chosen = wanted.intersect(known.toSet())
        val bitmap = createBitmap(WIDTH, form.height)
        val canvas = Canvas(bitmap)
        val lake = ground == Ground.LAKE
        val p = if (ground == Ground.LIGHT) Palette.Light else Palette.Dark
        val ink = if (lake) Color.White else p.text
        val soft = if (lake) Color.White.copy(alpha = 0.82f) else p.quiet
        // The words stand in the sky, and the numbers on the water.
        val horizon =
            when (form) {
                Form.TALL -> 0.5f
                Form.UPRIGHT -> 0.38f
                Form.SQUARE -> 0.33f
            }
        val pen = Pen(canvas, context, ink.toArgb(), soft.toArgb())

        var start = 84f
        if (lake) {
            shore(horizon).draw(canvas, WIDTH.toFloat(), form.height.toFloat())
            pen.shade(horizon * WIDTH)
        } else canvas.drawColor(p.background.toArgb())
        start = pen.text(title, EDGE, start, 62f, SEMI, ink.toArgb(), INNER)
        val lines =
            listOfNotNull(
                date.takeIf { Detail.DATE in chosen },
                place.takeIf { Detail.PLACE in chosen },
            )
        for (line in lines) start =
            pen.text(line, EDGE, start + 6, 36f, NORMAL, soft.toArgb(), INNER)
        start += 44
        if (lake) start = max(start, horizon * WIDTH + 56)

        val blocks = mutableListOf<Block>()
        blocks += Block(136f) { top, unit -> pen.values(main(), top, unit, 92f, LIGHT, 34f) }
        for (line in others(chosen).chunked(3)) blocks +=
            Block(100f) { top, unit -> pen.values(line, top, unit, 56f, NORMAL, 29f) }
        for (detail in listOf(Detail.PACE_CURVE, Detail.HEART_CURVE, Detail.HEIGHT_CURVE)) {
            val metric = curveOf(detail)?.takeIf { detail in chosen } ?: continue
            val colour = if (lake && detail == Detail.PACE_CURVE) Color.White else metric.color(p)
            blocks += Block(190f) { top, unit -> curve(pen, metric, colour.toArgb(), top, unit) }
        }
        if (Detail.KILOMETRES in chosen)
            blocks += Block(190f) { top, unit -> kilometres(pen, p, lake, top, unit) }
        if (Detail.ZONES in chosen) blocks += Block(150f) { top, unit -> zones(pen, p, top, unit) }

        val end = form.height - 104f
        val route = Detail.ROUTE in chosen
        val free = end - start
        val fixed = blocks.sumOf { it.height.toDouble() }.toFloat() + GAP * (blocks.size - 1)
        val least = if (route) LEAST_ROUTE + GAP else 0f
        val unit = min(if (route) 1f else 1.3f, free / (fixed + least))
        var top = start
        if (route) {
            val high = free - (fixed + GAP) * unit
            route(canvas, RectF(EDGE, top, WIDTH - EDGE, top + high), p, lake)
            top += high + GAP * unit
        }
        for (block in blocks) {
            block.draw(top, unit)
            top += (block.height + GAP) * unit
        }
        pen.text("Kinora", EDGE, form.height - 78f, 32f, SEMI, soft.toArgb(), INNER)
        return Picture(bitmap, unit < 0.7f)
    }

    /** The shape alone, without streets: it doesn't say where it was. */
    private fun route(canvas: Canvas, room: RectF, p: Palette, lake: Boolean) {
        val track = result.track
        val shrink = cos(Math.toRadians(track.first().latitude))
        val xs = track.map { it.longitude * shrink }
        val ys = track.map { -it.latitude }
        val wide = max(1e-9, xs.max() - xs.min())
        val high = max(1e-9, ys.max() - ys.min())
        val west = xs.min()
        val north = ys.min()
        val scale = min((room.width() - 40) / wide, (room.height() - 40) / high)
        val left = room.centerX() - wide * scale / 2
        val top = room.centerY() - high * scale / 2
        fun x(i: Int) = (left + (xs[i] - west) * scale).toFloat()
        fun y(i: Int) = (top + (ys[i] - north) * scale).toFloat()
        val path = Path().apply { moveTo(x(0), y(0)) }
        for (i in 1 until track.size) path.lineTo(x(i), y(i))
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 11f
                color = if (lake) Color.White.toArgb() else p.lake.toArgb()
            }
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x(track.lastIndex), y(track.lastIndex), 21f, paint)
        paint.color = p.sun.toArgb()
        canvas.drawCircle(x(track.lastIndex), y(track.lastIndex), 14f, paint)
    }

    private fun curve(pen: Pen, metric: Metric, colour: Int, top: Float, unit: Float) {
        val average =
            if (metric == Metric.ELEVATION)
                resources.getString(R.string.climbed_m, (row.climbed ?: 0.0).roundToInt())
            else
                metric.of(row)?.let {
                    resources.getString(
                        R.string.average_of,
                        "${metric.text(it)} ${resources.getString(metric.unit)}",
                    )
                }
        pen.heading(resources.getString(metric.title), average.orEmpty(), top, unit)
        val values = result.moments.map(metric::of)
        val axis = metric.axisOf(values.filterNotNull(), wide = false)
        val roof = top + 56 * unit
        val floor = top + 190 * unit
        val path = Path()
        var open = false
        values.forEachIndexed { i, value ->
            if (value == null) {
                open = false
                return@forEachIndexed
            }
            val part =
                ((value - axis.low) / (axis.high - axis.low)).coerceIn(0.0, 1.0).let {
                    if (metric.upsideDown) 1 - it else it
                }
            val x = EDGE + INNER * i / (values.size - 1)
            val y = floor - (floor - roof) * part.toFloat()
            if (open) path.lineTo(x, y) else path.moveTo(x, y)
            open = true
        }
        pen.line(path, colour, 5f)
    }

    private fun kilometres(pen: Pen, p: Palette, lake: Boolean, top: Float, unit: Float) {
        val fastest = whole.minOf { it.pace }
        val slowest = whole.maxOf { it.pace }
        pen.heading(
            kilometresTitle(),
            resources.getString(R.string.share_fastest_of, paceOf(fastest)),
            top,
            unit,
        )
        val roof = top + 62 * unit
        val floor = top + 190 * unit
        val slot = INNER / whole.size
        val wide = min(slot * 0.76f, 90f)
        whole.forEachIndexed { i, split ->
            val part =
                if (slowest > fastest) 1 - 0.55 * (split.pace - fastest) / (slowest - fastest)
                else 1.0
            val x = EDGE + slot * i + (slot - wide) / 2
            val colour =
                if (split.pace == fastest) p.sun
                else if (lake) Color.White.copy(alpha = 0.6f) else p.shallow
            pen.bar(
                RectF(x, floor - (floor - roof) * part.toFloat(), x + wide, floor),
                colour.toArgb(),
                min(10f, wide / 3),
            )
        }
    }

    private fun zones(pen: Pen, p: Palette, top: Float, unit: Float) {
        pen.heading(resources.getString(R.string.time_in_zones), "", top, unit)
        val all = zones()
        val sum = all.sumOf { it.third }.toFloat()
        var x = EDGE
        val roof = top + 56 * unit
        for ((i, _, ms) in all) {
            val wide = INNER * ms / sum
            if (wide > 6)
                pen.bar(RectF(x + 2, roof, x + wide - 2, roof + 30 * unit), p.zones[i].toArgb(), 6f)
            x += wide
        }
        val column = INNER / all.size
        for ((i, name, ms) in all) {
            val left = EDGE + column * i
            pen.dot(left + 8 * unit, roof + 58 * unit, 8 * unit, p.zones[i].toArgb())
            pen.small(name, left + 24 * unit, roof + 44 * unit, 25 * unit, column - 30 * unit)
            pen.small(
                Format.clock(ms),
                left + 24 * unit,
                roof + 72 * unit,
                25 * unit,
                column - 30 * unit,
            )
        }
    }

    /** Writes and draws with the font and the colours of the picture. */
    private class Pen(
        private val canvas: Canvas,
        context: Context,
        private val ink: Int,
        private val soft: Int,
    ) {
        private val font: Typeface? =
            ResourcesCompat.getFont(context, at.stefl.kinora.shared.R.font.hanken_grotesk)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun letters(size: Float, weight: Int, colour: Int) =
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = font
                fontVariationSettings = "'wght' $weight"
                textSize = size
                color = colour
            }

        /** One line below [top], cut when it is longer than [room]. Returns where it ends. */
        fun text(
            text: String,
            left: Float,
            top: Float,
            size: Float,
            weight: Int,
            colour: Int,
            room: Float,
        ): Float {
            val letters = letters(size, weight, colour)
            // A long title gets smaller first.
            val wide = letters.measureText(text)
            if (wide > room) letters.textSize = size * max(0.7f, room / wide)
            val cut = TextUtils.ellipsize(text, letters, room, TextUtils.TruncateAt.END)
            canvas.drawText(cut, 0, cut.length, left, top + size, letters)
            return top + size * 1.25f
        }

        fun small(text: String, left: Float, top: Float, size: Float, room: Float) {
            text(text, left, top, size, NORMAL, soft, room)
        }

        /** Up to three beside each other. */
        fun values(
            values: List<Pair<String, String>>,
            top: Float,
            unit: Float,
            size: Float,
            weight: Int,
            label: Float,
        ) {
            val column = INNER / 3
            values.forEachIndexed { i, (value, name) ->
                val left = EDGE + column * i
                text(value, left, top, size * unit, weight, ink, column - 24)
                text(name, left, top + size * 1.16f * unit, label * unit, NORMAL, soft, column - 24)
            }
        }

        fun heading(name: String, right: String, top: Float, unit: Float) {
            text(name, EDGE, top, 32 * unit, SEMI, ink, INNER * 0.55f)
            val letters = letters(30 * unit, NORMAL, soft)
            canvas.drawText(
                right,
                WIDTH - EDGE - letters.measureText(right),
                top + 32 * unit,
                letters,
            )
        }

        fun line(path: Path, colour: Int, width: Float) {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = width
            paint.color = colour
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }

        fun bar(room: RectF, colour: Int, round: Float) {
            paint.color = colour
            canvas.drawRoundRect(room, round, round, paint)
        }

        fun dot(x: Float, y: Float, size: Float, colour: Int) {
            paint.color = colour
            canvas.drawCircle(x, y, size, paint)
        }

        /**
         * Makes the sky a little darker down to [end], so that white words are readable at noon.
         */
        fun shade(end: Float) {
            paint.shader =
                LinearGradient(
                    0f,
                    0f,
                    0f,
                    end,
                    0x59000000,
                    0,
                    Shader.TileMode.CLAMP,
                )
            paint.color = -0x1000000
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), end, paint)
            paint.shader = null
        }
    }

    private companion object {
        const val WIDTH = 1080
        const val EDGE = 76f
        const val INNER = WIDTH - 2 * EDGE
        const val GAP = 44f
        const val LEAST_ROUTE = 300f
        const val LIGHT = 300
        const val NORMAL = 400
        const val SEMI = 600
    }
}
