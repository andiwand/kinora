package at.stefl.kinora.shared

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase

private fun depth(phase: Phase) =
    when (phase) {
        Phase.AWAKE -> 0.03f
        Phase.DREAM -> 0.343f
        Phase.LIGHT -> 0.657f
        Phase.DEEP -> 0.97f
    }

/**
 * You sink into the water: the deeper the line, the deeper the sleep. Each depth has its name in a
 * column of the width [names] on the left, where the curve never comes. [marker] is a place in the
 * night from 0 to 1.
 */
@Composable
fun Dive(
    night: Night,
    names: Dp,
    style: TextStyle,
    stroke: Dp,
    soft: Dp,
    modifier: Modifier,
    marker: Float? = null,
) {
    if (!night.hasPhases) {
        Spacer(modifier)
        return
    }
    val measurer = rememberTextMeasurer()
    val levels =
        listOf(
            Phase.AWAKE to stringResource(R.string.phase_awake),
            Phase.DREAM to stringResource(R.string.phase_dream),
            Phase.LIGHT to stringResource(R.string.phase_light),
            Phase.DEEP to stringResource(R.string.phase_deep),
        )
    Canvas(modifier.clearAndSetSemantics {}) {
        val left = names.toPx()
        val wide = size.width - left
        for ((phase, name) in levels) {
            val y = depth(phase) * size.height
            drawLine(
                Color.White.copy(alpha = 0.16f),
                Offset(left, y),
                Offset(size.width, y),
                1.dp.toPx(),
            )
            val text = measurer.measure(name, style, maxLines = 1)
            drawText(text, topLeft = Offset(0f, y - text.size.height / 2f))
        }
        val length = (night.to - night.from).toFloat()
        val path = Path().apply { moveTo(left, 0f) }
        var before = 0f
        for (span in night.phases) {
            val y = depth(span.phase) * size.height
            val x = left + (span.from - night.from) / length * wide
            val end = left + (span.to - night.from) / length * wide
            val turn = minOf(soft.toPx(), (end - x) / 2)
            path.cubicTo(x + turn * 0.4f, before, x + turn * 0.4f, y, x + turn, y)
            path.lineTo((end - turn * 0.2f).coerceAtLeast(x + turn), y)
            before = y
        }
        path.lineTo(size.width, before)
        val point = marker?.let { path.at(left + it * wide) }
        path.lineTo(size.width, 0f)
        val line = Color(0xFFCFE0F2)
        drawPath(path, line.copy(alpha = 0.12f))
        drawPath(
            path,
            line,
            style = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        if (point != null) {
            drawLine(
                Color.White.copy(alpha = 0.5f),
                Offset(point.x, 0f),
                Offset(point.x, size.height),
                1.dp.toPx(),
            )
            drawCircle(Color(0xFF14283A), 9.dp.toPx(), point)
            drawCircle(line, 6.5.dp.toPx(), point)
        }
    }
}

/** The point of a line that only runs to the right. */
private fun Path.at(x: Float): Offset {
    val measure = PathMeasure().also { it.setPath(this, false) }
    var low = 0f
    var high = measure.length
    repeat(20) {
        val middle = (low + high) / 2
        if (measure.getPosition(middle).x < x) low = middle else high = middle
    }
    return Offset(x, measure.getPosition(high).y)
}
