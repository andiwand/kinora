package at.stefl.kinora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.night
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.NightRow
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.Shore
import at.stefl.kinora.shared.ShoreView
import at.stefl.kinora.shared.Sky
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.toRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import kotlinx.coroutines.launch

/** Always dark: it is night here. */
@Composable
fun SleepScreen(library: Library, bottom: Int) =
    CompositionLocalProvider(
        LocalPalette provides Palette.Dark,
        LocalContentColor provides Palette.Dark.text,
    ) {
        SleepContent(library, bottom)
    }

@Composable
private fun SleepContent(library: Library, bottom: Int) {
    val nights by remember { library.store.watchNights(14) }.collectAsState(null)
    val settings by library.settings.data.collectAsState()
    val rows = nights ?: return
    var chosen by remember { mutableStateOf<Long?>(null) }
    var editing by remember { mutableStateOf(false) }
    val row = rows.firstOrNull { it.day == chosen } ?: rows.firstOrNull()

    StatusIcons(true)
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.background)) {
        val width = maxWidth
        Box(Modifier.verticalScroll(scroll)) {
            val night = remember(row) { row?.toNight() }
            ShoreView(
                Shore(
                    Sky.NIGHT,
                    emptyList(),
                    3f,
                    0.873f,
                    0.267f,
                    moon = true,
                    bodyX = 0.76f,
                    bodyY = 0.687f,
                    bodySize = 0.057f,
                    floor = palette.background.toArgb(),
                ),
                Modifier.fillMaxWidth().aspectRatio(300f / 474).clearAndSetSemantics {},
            )
            Column(Modifier.statusBarsPadding().padding(top = 26.dp)) {
                Column(Modifier.padding(horizontal = 32.dp)) {
                    if (night == null) {
                        Text(
                            stringResource(R.string.no_night),
                            style = Type.headline,
                            color = palette.text,
                        )
                        Quiet(
                            stringResource(R.string.no_night_hint),
                            Modifier.width(300.dp).padding(top = 6.dp),
                        )
                    } else {
                        val date = LocalDate.ofEpochDay(row!!.day)
                        Quiet(
                            stringResource(
                                R.string.night_to,
                                date.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
                            )
                        )
                        Text(hoursText(night.asleep), style = Type.hero, color = palette.text)
                        Text(
                            sleepSentence(night, settings.sleepGoalMinutes),
                            style = Type.sentence,
                            color = palette.text,
                        )
                    }
                }
            }
            // The dive starts where the water does.
            Column(Modifier.padding(top = width * 0.873f)) {
                if (night != null) {
                    Dive(night, Modifier.padding(horizontal = 32.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                        Arrangement.SpaceBetween,
                    ) {
                        Quiet(clockOf(night.from))
                        Quiet(clockOf(night.to))
                    }
                    Column(
                        Modifier.padding(horizontal = EDGE, vertical = GAP),
                        Arrangement.spacedBy(GAP),
                    ) {
                        if (night.hasPhases) Phases(night)
                        Quiet(
                            when {
                                row!!.source == "i" -> stringResource(R.string.phases_health)
                                !night.hasPhases -> stringResource(R.string.phases_none)
                                else -> stringResource(R.string.phases_estimate)
                            },
                            Modifier.padding(horizontal = 12.dp),
                        )
                        Weeks(rows, row, settings.sleepGoalMinutes) { chosen = it }
                        night.lowestHeartRate?.let {
                            Card(Modifier.fillMaxWidth()) {
                                Quiet(stringResource(R.string.lowest_heart))
                                Number("$it", stringResource(R.string.bpm), color = palette.text)
                            }
                        }
                        Pill(stringResource(R.string.correct_times)) { editing = true }
                    }
                }
                Spacer(Modifier.height(bottom.dp))
            }
        }
        TopFade(scroll)
    }
    if (editing && row != null) EditNight(library, row) { editing = false }
}

@Composable
private fun sleepSentence(night: Night, goal: Int): String {
    val middle = (night.from + night.to) / 2
    val deepEarly =
        night.phases.filter { it.phase == Phase.DEEP && it.from < middle }.sumOf { it.minutes }
    return when {
        night.asleep < goal - 90 -> stringResource(R.string.sleep_short)
        night.minutes(Phase.AWAKE) > 45 -> stringResource(R.string.sleep_restless)
        deepEarly * 2 > night.minutes(Phase.DEEP) && deepEarly > 30 ->
            stringResource(R.string.sleep_deep_early)
        night.asleep >= goal -> stringResource(R.string.sleep_long)
        else -> stringResource(R.string.sleep_calm)
    }
}

/** You sink into the water: the deeper the line, the deeper the sleep. */
@Composable
private fun Dive(night: Night, modifier: Modifier) {
    val line = Color(0xFFCFE0F2)
    Canvas(modifier.fillMaxWidth().height(200.dp).clearAndSetSemantics {}) {
        for (depth in listOf(0.3f, 0.62f, 0.98f)) drawLine(
            Color.White.copy(alpha = 0.13f),
            Offset(0f, depth * size.height),
            Offset(size.width, depth * size.height),
            1.dp.toPx(),
        )
        if (!night.hasPhases) return@Canvas
        val length = (night.to - night.from).toFloat()
        val path = Path().apply { moveTo(0f, 0f) }
        var before = 0f
        for (span in night.phases) {
            val y =
                when (span.phase) {
                    Phase.AWAKE -> 0.03f
                    Phase.DREAM -> 0.3f
                    Phase.LIGHT -> 0.62f
                    Phase.DEEP -> 0.98f
                } * size.height
            val x = (span.from - night.from) / length * size.width
            val end = (span.to - night.from) / length * size.width
            val soft = minOf(12.dp.toPx(), (end - x) / 2)
            path.cubicTo(x + soft * 0.4f, before, x + soft * 0.4f, y, x + soft, y)
            path.lineTo((end - soft * 0.2f).coerceAtLeast(x + soft), y)
            before = y
        }
        path.lineTo(size.width, before)
        path.lineTo(size.width, 0f)
        drawPath(path, line.copy(alpha = 0.12f))
        drawPath(
            path,
            line,
            style =
                Stroke(
                    3.6.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
        )
    }
}

@Composable
private fun Phases(night: Night) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for ((phase, name) in
                listOf(
                    Phase.DREAM to stringResource(R.string.phase_dream),
                    Phase.LIGHT to stringResource(R.string.phase_light),
                    Phase.DEEP to stringResource(R.string.phase_deep),
                    Phase.AWAKE to stringResource(R.string.phase_awake),
                )) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(11.dp).clip(CircleShape).background(palette.of(phase)))
                    Quiet(name, Modifier.padding(start = 6.dp))
                }
                Text(hoursText(night.minutes(phase)), style = Type.title, color = palette.text)
            }
        }
    }
}

@Composable
private fun Weeks(rows: List<NightRow>, selected: NightRow, goal: Int, choose: (Long) -> Unit) {
    val today = LocalDate.now().toEpochDay()
    val nights = remember(rows) { rows.associate { it.day to it.toNight().asleep } }
    val known = (today - 6..today).mapNotNull { nights[it] }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(stringResource(R.string.last_week), style = Type.title, color = palette.text)
            if (known.isNotEmpty())
                Quiet(stringResource(R.string.average_of, hoursText(known.average().toLong())))
        }
        Row(
            Modifier.fillMaxWidth().height(140.dp).padding(top = 12.dp),
            Arrangement.SpaceBetween,
            Alignment.Bottom,
        ) {
            for (day in today - 6..today) {
                val asleep = nights[day]
                Column(
                    Modifier.width(40.dp).clickable(enabled = asleep != null) { choose(day) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.padding(bottom = 4.dp)
                            .fillMaxWidth()
                            .height(
                                if (asleep == null) 9.dp
                                else (88f * asleep / (goal + 60)).coerceIn(12f, 100f).dp
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (asleep == null) palette.pale
                                else if (day == selected.day) palette.dream else palette.light
                            )
                    )
                    Quiet(
                        LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditNight(library: Library, row: NightRow, onDone: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val from = Instant.ofEpochSecond(row.start * 60).atZone(zone)
    val to = Instant.ofEpochSecond(row.stop * 60).atZone(zone)
    val start = rememberTimePickerState(from.hour, from.minute, true)
    val stop = rememberTimePickerState(to.hour, to.minute, true)
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = palette.card,
        title = { Text(stringResource(R.string.correct_times), color = palette.text) },
        text = {
            Column {
                Quiet(stringResource(R.string.fell_asleep))
                TimeInput(start)
                Quiet(stringResource(R.string.woke_up))
                TimeInput(stop)
            }
        },
        confirmButton = {
            TextButton({
                scope.launch {
                    val day = LocalDate.ofEpochDay(row.day)
                    // Not every day has 24 hours.
                    fun minute(day: LocalDate, time: TimePickerState) =
                        day.atTime(time.hour, time.minute).atZone(zone).toEpochSecond() / 60
                    val end = minute(day, stop)
                    // Later than the end can only be the evening before.
                    val begin =
                        minute(day, start).takeIf { it < end } ?: minute(day.minusDays(1), start)
                    val minutes = library.store.minutes(begin, end).map { it.toMinute() }
                    library.store.putNight(night(begin, end, minutes).toRow(row.day, "u"))
                    onDone()
                }
            }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}
