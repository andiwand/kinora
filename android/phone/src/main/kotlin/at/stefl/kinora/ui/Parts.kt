package at.stefl.kinora.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import at.stefl.kinora.R
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.Shore
import at.stefl.kinora.shared.ShoreView
import at.stefl.kinora.shared.curve
import at.stefl.kinora.shared.nightShore
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.shoreAt
import java.util.Locale

val EDGE = 20.dp

/** The land is a little larger here than on the watch. */
private const val ZOOM = 1.35f

/**
 * Every page with the lake has it at the same place, so that it stands still from page to page. The
 * water starts at [HORIZON], and what lies on it at [ASHORE]. Both are parts of the width.
 */
const val HORIZON = 0.72f
const val ASHORE = 250f / 300
val GAP = 13.dp

/** The lake at this [hour]. */
@Composable fun lake(hour: Float): Shore = shoreAt(hour, HORIZON, palette.background.toArgb(), ZOOM)

/** The lake at night, with the moon on the right, beside the words. */
@Composable fun lakeAtNight(): Shore = nightShore(HORIZON, 0.91f, palette.background.toArgb(), ZOOM)

/** The picture of it, at the top of a page. It fades out at [end], a part of the width. */
@Composable
fun Lake(shore: Shore, end: Float = 330f / 300) =
    ShoreView(shore, Modifier.fillMaxWidth().aspectRatio(1 / end).clearAndSetSemantics {})

/**
 * The words in the sky. What follows starts on the water, or below them when they need more room.
 */
@Composable
fun InTheSky(content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().aspectRatio(1 / ASHORE))
        content()
    }

/** How far one can scroll until the first card reaches the clock, in pixels. */
@Composable
fun skyHeight(): Int =
    (LocalWindowInfo.current.containerSize.width * ASHORE).toInt() -
        with(LocalDensity.current) { 50.dp.roundToPx() }

@Composable
fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 21.dp, vertical = 18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(32.dp))
            .background(palette.card)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(padding),
        content = content,
    )
}

/** One of a few, side by side. */
@Composable
fun Choices(
    names: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    choose: (Int) -> Unit,
) {
    // Four of them have no room in one row when the letters are large.
    val two = names.size > 3 && LocalDensity.current.fontScale > 1.2f
    Column(
        modifier
            .fillMaxWidth()
            .clip(if (two) RoundedCornerShape(28.dp) else CircleShape)
            .background(palette.pale)
            .padding(4.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        for (row in names.withIndex().chunked(if (two) 2 else names.size)) Row(
            Modifier.fillMaxWidth(),
            Arrangement.spacedBy(4.dp),
        ) {
            for ((i, name) in row) {
                val on = i == selected
                Box(
                    Modifier.weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(if (on) palette.card else Color.Transparent)
                        .selectable(on, role = Role.RadioButton) { choose(i) }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        name,
                        style = Type.label,
                        color = if (on) palette.text else palette.quiet,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier, color: Color = palette.quiet) =
    Text(text, modifier, style = Type.label, color = color)

/** A number with its unit, on one line. */
@Composable
fun Number(value: String, unit: String = "", small: Boolean = false, color: Color = palette.text) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = if (small) Type.numberSmall else Type.number, color = color)
        if (unit.isNotEmpty()) Quiet(unit, Modifier.padding(start = 6.dp, bottom = 3.dp))
    }
}

/** The title of a card on the left, what it comes to on the right. */
@Composable
fun CardTitle(title: String, right: String = "") {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = Type.title)
        if (right.isNotEmpty()) Quiet(right, Modifier.padding(start = 12.dp))
    }
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .heightIn(min = 50.dp)
            .clip(CircleShape)
            .background(if (strong) palette.lake else palette.pale)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Type.button,
            color = if (strong) palette.onLake else palette.text,
            textAlign = TextAlign.Center,
        )
    }
}

/** What was typed as a number, with a comma or a point. Null when it is none or out of [range]. */
fun numberOf(text: String, range: ClosedFloatingPointRange<Double>): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in range }

/** A field for a number. It turns red when it can't be one, and empty always is allowed. */
@Composable
fun NumberField(
    label: String,
    value: String,
    range: ClosedFloatingPointRange<Double>,
    modifier: Modifier = Modifier,
    change: (String) -> Unit,
) =
    OutlinedTextField(
        value,
        change,
        modifier,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        isError = value.isNotBlank() && numberOf(value, range) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )

@Composable
fun IconButton(icon: ImageVector, label: String, tint: Color = palette.text, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(26.dp), tint)
    }
}

/** The language of the screen, also right after it was changed. */
val locale: Locale
    @Composable get() = LocalConfiguration.current.locales[0]

/**
 * Keeps the clock and the battery readable while a page scrolls below them, [from] so many pixels.
 */
@Composable
fun BoxScope.TopFade(scroll: ScrollState, from: Int = 40, back: Color = palette.background) {
    val moved by remember(scroll, from) { derivedStateOf { scroll.value > from } }
    val shown by animateFloatAsState(if (moved) 1f else 0f, label = "fade")
    Box(
        Modifier.align(Alignment.TopCenter)
            .fillMaxWidth()
            .graphicsLayer { alpha = shown }
            .background(
                Brush.verticalGradient(
                    0f to back,
                    0.7f to back.copy(alpha = 0.9f),
                    1f to back.copy(alpha = 0f),
                )
            )
            .statusBarsPadding()
            .height(18.dp)
    )
}

/**
 * The same for a page that begins with the [sky], until it has scrolled away by [height] pixels.
 * The icons of the status bar change with it.
 */
@Composable
fun BoxScope.SkyFade(scroll: ScrollState, sky: Shore, height: Int) {
    val above by remember(scroll, height) { derivedStateOf { scroll.value <= height } }
    StatusIcons(above || palette.dark)
    if (above) TopFade(scroll, back = Color(sky.top)) else TopFade(scroll, height)
}

/** Light or dark icons in the status bar, by what is behind them. */
@Composable
fun StatusIcons(onDark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val usual = !LocalPalette.current.dark
    DisposableEffect(onDark, usual) {
        val bars = WindowCompat.getInsetsController(window, view)
        val wish = Behind(onDark)
        behind += wish
        bars.isAppearanceLightStatusBars = !onDark
        onDispose {
            behind -= wish
            // Two pages are there while one slides away. The one that came last decides.
            bars.isAppearanceLightStatusBars = behind.lastOrNull()?.let { !it.dark } ?: usual
        }
    }
}

private class Behind(val dark: Boolean)

private val behind = mutableListOf<Behind>()

/** The running average of a week, so that a small line shows the way and not every day. */
fun soften(values: List<Double>): List<Double> =
    if (values.size < 10) values else values.windowed(7) { it.average() }

/** A page below the main ones: a way back, a title, cards. */
@Composable
fun Page(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.verticalScroll(scroll)) {
            Row(
                Modifier.statusBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
                Text(title, Modifier.weight(1f).padding(start = 4.dp), style = Type.title)
                actions()
            }
            Column(
                Modifier.padding(horizontal = EDGE).navigationBarsPadding().padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(GAP),
                content = content,
            )
        }
        TopFade(scroll)
    }
}

enum class Tab(val icon: ImageVector) {
    DAY(Icons.Day),
    TRAINING(Icons.Training),
    SLEEP(Icons.Sleep),
    BODY(Icons.Body),
}

@Composable
fun Dock(selected: Tab, modifier: Modifier = Modifier, onSelect: (Tab) -> Unit) {
    val names =
        listOf(
            stringResource(R.string.tab_day),
            stringResource(R.string.tab_training),
            stringResource(R.string.tab_sleep),
            stringResource(R.string.tab_body),
        )
    Row(
        modifier
            .fillMaxWidth()
            .shadow(if (palette.dark) 0.dp else 14.dp, CircleShape, spotColor = Color(0xFF0D3B45))
            .clip(CircleShape)
            .background(if (palette.dark) Color(0xFF16353B) else palette.card)
            .height(76.dp)
            .padding(horizontal = 8.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Tab.entries.forEachIndexed { i, tab ->
            val on = tab == selected
            Box(
                Modifier.size(58.dp)
                    .clip(CircleShape)
                    .background(if (on) palette.pale else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(tab) }
                    .semantics {
                        contentDescription = names[i]
                        this.selected = on
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    tab.icon,
                    null,
                    Modifier.size(28.dp),
                    if (on) palette.lake else palette.quiet,
                )
            }
        }
    }
}

/**
 * Leads to the page where a workout starts. It isn't a place like the others, so it is no part of
 * the dock.
 */
@Composable
fun GoButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val name = stringResource(R.string.tab_start)
    Box(
        modifier
            .size(76.dp)
            .shadow(if (palette.dark) 0.dp else 14.dp, CircleShape, spotColor = Color(0xFF0D3B45))
            .clip(CircleShape)
            .background(palette.lake)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Play, null, Modifier.size(32.dp), palette.onLake)
    }
}

// Charts. They draw what is there; no value is a gap, never a zero.

private fun DrawScope.ring(
    center: Offset,
    radius: Float,
    width: Float,
    part: Float,
    color: Color,
    back: Color,
) {
    drawCircle(back, radius, center, style = Stroke(width))
    val sweep = 360 * part.coerceIn(0f, 1f)
    if (part >= 1) drawCircle(color, radius, center, style = Stroke(width))
    else if (part > 0)
        drawArc(
            color,
            -90f,
            sweep,
            false,
            center - Offset(radius, radius),
            Size(radius * 2, radius * 2),
            style = Stroke(width, cap = StrokeCap.Round),
        )
}

/** Steps outside, moving minutes, floors inside; each against its goal. */
@Composable
fun Rings(steps: Float, moving: Float, floors: Float, modifier: Modifier = Modifier) {
    val p = palette
    Canvas(modifier) {
        val unit = size.minDimension / 120
        ring(center, 53 * unit, 10 * unit, steps, p.lake, p.pale)
        ring(center, 39 * unit, 10 * unit, moving, p.sun, p.sunPale)
        ring(center, 25 * unit, 10 * unit, floors, Color(0xFF8DBDB8), p.pale.copy(alpha = 0.6f))
    }
}

@Composable
fun SmallRing(part: Float, modifier: Modifier = Modifier) {
    val p = palette
    Canvas(modifier) {
        val unit = size.minDimension / 28
        ring(center, 11 * unit, 5 * unit, part, p.lake, p.pale)
    }
}

fun smooth(points: List<Offset>): Path = curve(points.map { it.x to it.y }).asComposePath()

/** A line without axes, for a card. */
@Composable
fun Spark(values: List<Double>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(30.dp)) {
        if (values.size < 2) return@Canvas
        val low = values.min()
        val span = (values.max() - low).takeIf { it > 0 } ?: 1.0
        val points = values.mapIndexed { i, v ->
            Offset(
                i * size.width / (values.size - 1),
                (size.height * (0.9 - 0.8 * (v - low) / span)).toFloat(),
            )
        }
        drawPath(
            smooth(points),
            color,
            style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** A curve with a soft area below it. Gaps stay open. [marker] is a place from 0 to 1. */
@Composable
fun Curve(
    values: List<Double?>,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 92.dp,
    marker: Float? = null,
    low: Double? = null,
    high: Double? = null,
    upsideDown: Boolean = false,
    /** Lines and colours for the zones of the heart. */
    bands: Bands? = null,
) {
    val ink = palette.text
    Canvas(modifier.fillMaxWidth().height(height)) {
        val known = values.filterNotNull()
        if (known.size >= 2) {
            val bottom = low ?: known.min()
            val span = ((high ?: known.max()) - bottom).takeIf { it > 0 } ?: 1.0
            val colors =
                bands?.brush(bottom, bottom + span, size.height * 0.06f, size.height * 0.96f)
            for (edge in bands?.edges.orEmpty()) {
                val part = (edge - bottom) / span
                if (part <= 0 || part >= 1) continue
                val at = (size.height * (0.96 - 0.9 * part)).toFloat()
                drawLine(bands!!.of(edge), Offset(0f, at), Offset(size.width, at), 1.dp.toPx())
            }
            var run = mutableListOf<Offset>()
            fun finish() {
                if (run.size > 1) {
                    val line = smooth(run)
                    val area =
                        Path().apply {
                            addPath(line)
                            lineTo(run.last().x, size.height)
                            lineTo(run.first().x, size.height)
                            close()
                        }
                    if (colors != null) drawPath(area, colors, alpha = 0.16f)
                    else
                        drawPath(
                            area,
                            Brush.verticalGradient(
                                listOf(color.copy(alpha = 0.28f), color.copy(alpha = 0.01f))
                            ),
                        )
                    drawPath(
                        line,
                        colors ?: SolidColor(color),
                        style =
                            Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                run = mutableListOf()
            }
            values.forEachIndexed { i, v ->
                if (v == null) finish()
                else {
                    val part =
                        ((v - bottom) / span).coerceIn(0.0, 1.0).let {
                            if (upsideDown) 1 - it else it
                        }
                    run +=
                        Offset(
                            i * size.width / (values.size - 1),
                            (size.height * (0.96 - 0.9 * part)).toFloat(),
                        )
                }
            }
            finish()
        }
        marker?.let {
            drawLine(
                ink.copy(alpha = 0.5f),
                Offset(it * size.width, 0f),
                Offset(it * size.width, size.height),
                1.dp.toPx(),
            )
        }
    }
}

@Composable
fun HourBars(steps: List<Int>, nowHour: Int, modifier: Modifier = Modifier) {
    val p = palette
    val best = steps.indices.maxByOrNull { steps[it] }?.takeIf { steps[it] > 0 }
    Canvas(modifier.fillMaxWidth().height(94.dp)) {
        val slot = size.width / 24
        val top = (steps.maxOrNull() ?: 0).coerceAtLeast(500)
        steps.forEachIndexed { hour, count ->
            // The root keeps a quiet hour visible beside a run.
            val height = maxOf(4.dp.toPx(), kotlin.math.sqrt(count.toFloat() / top) * size.height)
            drawRoundRect(
                if (hour > nowHour) p.pale else if (hour == best) p.sun else p.lake,
                Offset(hour * slot + slot * 0.13f, size.height - height),
                Size(slot * 0.74f, height),
                CornerRadius(4.dp.toPx()),
            )
        }
    }
}

@Composable
fun HourLabels() {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
        for (hour in 0..24 step 6) Quiet("$hour")
    }
}

fun Palette.of(phase: Phase) =
    when (phase) {
        Phase.AWAKE -> awake
        Phase.DREAM -> dream
        Phase.LIGHT -> light
        Phase.DEEP -> deep
    }

/** The phases as steps, the deeper the lower. */
@Composable
fun PhaseBars(night: Night, modifier: Modifier = Modifier) {
    val p = palette
    Canvas(modifier.fillMaxWidth().height(68.dp)) {
        val length = (night.to - night.from).toFloat().coerceAtLeast(1f)
        for (span in night.phases) {
            val top =
                when (span.phase) {
                    Phase.AWAKE -> 0f
                    Phase.DREAM -> 0.05f
                    Phase.LIGHT -> 0.36f
                    Phase.DEEP -> 0.68f
                }
            val x = (span.from - night.from) / length * size.width
            val width = (span.to - span.from) / length * size.width
            drawRoundRect(
                p.of(span.phase),
                Offset(x, top * size.height),
                Size((width - 1.5.dp.toPx()).coerceAtLeast(1f), size.height * 0.32f),
                CornerRadius(minOf(5.dp.toPx(), width / 3)),
            )
        }
    }
}

/** A labelled bar with its value, for kilometres and zones. */
@Composable
fun BarRow(label: String, value: String, part: Float, color: Color, labelWidth: Dp) {
    // Grows with the font of the system.
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 34.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Quiet(label, Modifier.padding(end = 8.dp).width(labelWidth * scale))
        Canvas(Modifier.weight(1f).height(18.dp)) {
            if (part > 0)
                drawRoundRect(
                    color,
                    size =
                        Size(maxOf(size.height, size.width * part.coerceIn(0f, 1f)), size.height),
                    cornerRadius = CornerRadius(size.height / 2),
                )
        }
        Text(
            value,
            Modifier.padding(start = 12.dp),
            style = Type.label,
            color = palette.quiet,
        )
    }
}

@Composable
fun Progress(part: Float, color: Color, back: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(back, cornerRadius = round)
        if (part > 0)
            drawRoundRect(
                color,
                size = Size(maxOf(size.height, size.width * part.coerceAtMost(1f)), size.height),
                cornerRadius = round,
            )
    }
}

/** The shape of a route, small. */
@Composable
fun RouteShape(shape: String, modifier: Modifier = Modifier, color: Color = palette.lake) {
    Canvas(modifier) {
        val points =
            shape.split(' ').mapNotNull { p ->
                val (x, y) =
                    p.split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 2 }
                        ?: return@mapNotNull null
                Offset(x / 100 * size.width, y / 100 * size.height)
            }
        if (points.size > 1)
            drawPath(
                smooth(points),
                color,
                style = Stroke(3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
    }
}

/** What stands where nothing has been measured yet: what is missing and what helps. */
@Composable
fun Empty(title: String, text: String, action: String? = null, onClick: () -> Unit = {}) {
    Card(Modifier.fillMaxWidth()) {
        Text(title, style = Type.title)
        Quiet(text, Modifier.padding(top = 4.dp))
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            Pill(action, strong = true, onClick = onClick)
        }
    }
}
