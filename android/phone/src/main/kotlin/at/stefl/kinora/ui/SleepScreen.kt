package at.stefl.kinora.ui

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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Night
import at.stefl.kinora.core.Phase
import at.stefl.kinora.core.night
import at.stefl.kinora.shared.BodyKind
import at.stefl.kinora.shared.Dive
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.LocalPalette
import at.stefl.kinora.shared.NightRow
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.ShoreView
import at.stefl.kinora.shared.nightShore
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.toRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import kotlin.math.roundToInt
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

/** The room for the names of the depths. */
private val NAMES = 60.dp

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
            var marker by remember(row) { mutableStateOf<Float?>(null) }
            ShoreView(
                nightShore(0.873f, 0.76f, palette.background.toArgb(), PHONE_ZOOM),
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
            val at = marker
            if (night != null && at != null)
                Box(
                    Modifier.padding(horizontal = 32.dp)
                        .fillMaxWidth()
                        .height(width * 0.873f - 8.dp),
                    Alignment.BottomStart,
                ) {
                    Reading(night, at)
                }
            // The dive starts where the water does.
            Column(Modifier.padding(top = width * 0.873f)) {
                if (night != null) {
                    val left = with(LocalDensity.current) { NAMES.toPx() }
                    val read = rememberUpdatedState { x: Float, width: Int ->
                        marker = ((x - left) / (width - left)).coerceIn(0f, 1f)
                    }
                    Dive(
                        night,
                        NAMES,
                        Type.label.copy(color = palette.quiet),
                        3.6.dp,
                        12.dp,
                        Modifier.padding(horizontal = 32.dp)
                            .fillMaxWidth()
                            .height(200.dp)
                            .then(if (night.hasPhases) Modifier.scrub(read) else Modifier),
                        marker,
                    )
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(start = 32.dp + NAMES, end = 32.dp, top = 6.dp),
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
                        Measured(library, row.day)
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

/** The time and the phase at a place in the night, above the line that marks it. */
@Composable
private fun Reading(night: Night, at: Float) {
    val minute = (night.from + (at * (night.to - night.from)).toLong()).coerceAtMost(night.to - 1)
    val phase = night.phaseAt(minute)
    Row(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val text = measurable.measure(constraints.copy(minWidth = 0))
            val left = NAMES.toPx()
            layout(constraints.maxWidth, text.height) {
                val x = left + at * (constraints.maxWidth - left) - text.width / 2f
                text.place(
                    x.roundToInt().coerceIn(0, maxOf(0, constraints.maxWidth - text.width)),
                    0,
                )
            }
        },
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Text(clockOf(minute), style = Type.title, color = palette.text, maxLines = 1)
        if (phase != null) Text(stringResource(nameOf(phase)), color = palette.text, maxLines = 1)
    }
}

private fun nameOf(phase: Phase) =
    when (phase) {
        Phase.AWAKE -> at.stefl.kinora.shared.R.string.phase_awake
        Phase.DREAM -> at.stefl.kinora.shared.R.string.phase_dream
        Phase.LIGHT -> at.stefl.kinora.shared.R.string.phase_light
        Phase.DEEP -> at.stefl.kinora.shared.R.string.phase_deep
    }

/** What was measured in this night besides the heart. */
@Composable
private fun Measured(library: Library, day: Long) {
    val known =
        listOf(
                BodyKind.BREATHING to Trend.BREATHING,
                BodyKind.OXYGEN to Trend.OXYGEN,
                BodyKind.SKIN_TEMPERATURE to Trend.SKIN,
            )
            .mapNotNull { (kind, trend) ->
                val rows by
                    remember(kind) { library.store.watchBody(kind.name, 60) }
                        .collectAsState(emptyList())
                rows.firstOrNull { dateOf(it.time).toEpochDay() == day }?.let { trend to it.value }
            }
    if (known.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            for ((trend, value) in known) Column(Modifier.weight(1f)) {
                Quiet(stringResource(trend.title))
                Text(
                    "${trend.text(value)} ${stringResource(trend.unit)}",
                    style = Type.title,
                    color = palette.text,
                )
            }
        }
    }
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

@Composable
private fun Phases(night: Night) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for ((phase, name) in
                listOf(
                    Phase.DREAM to stringResource(at.stefl.kinora.shared.R.string.phase_dream),
                    Phase.LIGHT to stringResource(at.stefl.kinora.shared.R.string.phase_light),
                    Phase.DEEP to stringResource(at.stefl.kinora.shared.R.string.phase_deep),
                    Phase.AWAKE to stringResource(at.stefl.kinora.shared.R.string.phase_awake),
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
