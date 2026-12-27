package at.stefl.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import at.stefl.kinora.HealthDoor
import at.stefl.kinora.KinoraApp
import at.stefl.kinora.R
import at.stefl.kinora.Scale
import at.stefl.kinora.ScaleEvent
import at.stefl.kinora.core.Estimate
import at.stefl.kinora.core.ScaleReading
import at.stefl.kinora.core.Usual
import at.stefl.kinora.core.axis
import at.stefl.kinora.core.estimate
import at.stefl.kinora.core.raceTime
import at.stefl.kinora.core.usual
import at.stefl.kinora.shared.BodyKind
import at.stefl.kinora.shared.BodyRow
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.SKY_INK
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * The estimate after each run that says something, oldest first. Each looks back at the last ten.
 */
fun vo2maxLine(rows: List<WorkoutRow>): List<Pair<Long, Estimate>> {
    val runs = rows.filter { it.vo2max != null }.sortedBy { it.startedAt }
    return runs.indices.mapNotNull { i ->
        estimate(runs.subList(maxOf(0, i - 9), i + 1).map { it.vo2max!! })?.let {
            runs[i].startedAt to it
        }
    }
}

@Composable
private fun rows(library: Library, kind: BodyKind, count: Int = 90): List<BodyRow> {
    val rows by
        remember(kind) { library.store.watchBody(kind.name, count) }.collectAsState(emptyList())
    return rows
}

@Composable
fun BodyScreen(library: Library, bottom: Int, open: (Route) -> Unit) {
    val workouts by remember { library.store.watchWorkouts() }.collectAsState(emptyList())
    val nights by remember { library.store.watchNights(28) }.collectAsState(emptyList())
    val resting = rows(library, BodyKind.RESTING_HEART_RATE)
    val variability = rows(library, BodyKind.VARIABILITY)
    val weight = rows(library, BodyKind.WEIGHT)
    val fat = rows(library, BodyKind.BODY_FAT)
    val breathing = rows(library, BodyKind.BREATHING)
    val skin = rows(library, BodyKind.SKIN_TEMPERATURE)
    val vo2max = remember(workouts) { vo2maxLine(workouts) }
    var weighing by rememberSaveable { mutableStateOf(false) }
    val hour = LocalTime.now().let { it.hour + it.minute / 60f }

    val scroll = rememberScrollState()
    val shore = lake(hour)
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Box {
                Lake(shore)
                val ink = SKY_INK
                Column {
                    InTheSky {
                        Column(
                            Modifier.statusBarsPadding()
                                .padding(horizontal = 32.dp, vertical = 26.dp)
                        ) {
                            Quiet(
                                stringResource(R.string.tab_body),
                                color = ink.copy(alpha = 0.75f),
                            )
                            Text(
                                bodySentence(resting, variability, breathing, skin),
                                Modifier.width(270.dp * LocalDensity.current.fontScale),
                                style = Type.headline,
                                color = ink,
                            )
                        }
                    }
                    Column(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(GAP)) {
                        Pair2(
                            {
                                Tile(
                                    it,
                                    stringResource(R.string.vo2max),
                                    vo2max.lastOrNull()?.let { (_, e) -> Format.orNone(e.value) },
                                    "",
                                    vo2max.map { (_, e) -> e.value },
                                    palette.lake,
                                    stringResource(R.string.vo2max_none),
                                ) {
                                    open(Route.Vo2max)
                                }
                            },
                            {
                                Tile(
                                    it,
                                    stringResource(R.string.resting_heart),
                                    resting.firstOrNull()?.let { r -> Format.orNone(r.value) },
                                    stringResource(R.string.bpm),
                                    resting.reversed().map { r -> r.value },
                                    palette.heart,
                                    stringResource(R.string.resting_none),
                                ) {
                                    open(Route.Follow(Trend.RESTING))
                                }
                            },
                        )
                        Pair2(
                            {
                                Tile(
                                    it,
                                    stringResource(R.string.variability),
                                    variability.firstOrNull()?.let { r -> Format.orNone(r.value) },
                                    stringResource(R.string.ms),
                                    variability.reversed().map { r -> r.value },
                                    palette.dusk,
                                    stringResource(R.string.variability_none),
                                ) {
                                    open(Route.Follow(Trend.VARIABILITY))
                                }
                            },
                            {
                                val asleep = nights.map { n -> n.toNight().asleep.toDouble() }
                                Tile(
                                    it,
                                    stringResource(R.string.sleep_average),
                                    if (asleep.isEmpty()) null
                                    else hoursText(asleep.average().toLong()),
                                    "",
                                    asleep.reversed(),
                                    palette.dusk,
                                    stringResource(R.string.resting_none),
                                ) {
                                    open(Route.Follow(Trend.SLEEP))
                                }
                            },
                        )
                        Pair2(
                            {
                                val highest = workouts.mapNotNull { w ->
                                    w.highestHeartRate?.toDouble()
                                }
                                Tile(
                                    it,
                                    stringResource(R.string.highest_heart),
                                    highest.maxOrNull()?.let { h -> Format.orNone(h) },
                                    stringResource(R.string.bpm),
                                    highest.reversed().takeLast(20),
                                    palette.heart,
                                    stringResource(R.string.highest_none),
                                ) {
                                    open(Route.Follow(Trend.HIGHEST))
                                }
                            },
                            {
                                Tile(
                                    it,
                                    stringResource(R.string.weight),
                                    weight.firstOrNull()?.let { r -> Format.decimal(r.value, 1) },
                                    stringResource(R.string.kg),
                                    weight.reversed().map { r -> r.value },
                                    palette.moss,
                                    stringResource(R.string.weight_none),
                                ) {
                                    if (weight.isEmpty()) weighing = true
                                    else open(Route.Follow(Trend.WEIGHT))
                                }
                            },
                        )
                        if (fat.isNotEmpty())
                            Card(Modifier.fillMaxWidth(), { open(Route.Follow(Trend.FAT)) }) {
                                Quiet(stringResource(R.string.body_fat))
                                Number(Format.decimal(fat.first().value, 1), "%")
                                Spark(
                                    fat.reversed().map { it.value },
                                    palette.moss,
                                    Modifier.padding(top = 8.dp),
                                )
                            }
                        Measured(library, open)
                        Quiet(
                            stringResource(R.string.not_medical),
                            Modifier.padding(horizontal = 12.dp),
                        )
                        Spacer(Modifier.height(bottom.dp))
                    }
                }
            }
        }
        SkyFade(scroll, shore, skyHeight())
    }
    if (weighing) WeighDialog(library, weight.firstOrNull()) { weighing = false }
}

/** What not everybody's devices measure. Without a value there is no tile. */
@Composable
private fun Measured(library: Library, open: (Route) -> Unit) {
    val today = today()
    val from = remember(today) { today.minusDays(89) }
    val known =
        listOf(
                Trend.READINESS,
                Trend.BREATHING,
                Trend.OXYGEN,
                Trend.SKIN,
                Trend.RAISED,
                Trend.STRESS,
            )
            .map { trend ->
                val values by
                    remember(trend, from) { trend.values(library, from) }
                        .collectAsState(emptyList())
                trend to values
            }
    for (pair in known.filter { it.second.isNotEmpty() }.chunked(2)) {
        @Composable
        fun Shown(entry: Pair<Trend, List<Pair<LocalDate, Double>>>, modifier: Modifier) {
            val (trend, values) = entry
            val (date, value) = values.last()
            Tile(
                modifier,
                stringResource(trend.title),
                trend.text(value),
                stringResource(trend.unit),
                values.map { it.second },
                trend.color(palette),
                "",
                // An import ends some day, and an old value is not the one of today.
                date.takeIf { it.isBefore(today.minusDays(2)) }?.format(DAY),
            ) {
                open(if (trend == Trend.READINESS) Route.Readiness else Route.Follow(trend))
            }
        }
        if (pair.size == 2) Pair2({ Shown(pair[0], it) }, { Shown(pair[1], it) })
        else Shown(pair[0], Modifier.fillMaxWidth())
    }
}

/** It speaks up only when something leaves the normal range of this person. */
@Composable
private fun bodySentence(
    resting: List<BodyRow>,
    variability: List<BodyRow>,
    breathing: List<BodyRow>,
    skin: List<BodyRow>,
): String {
    val recent = System.currentTimeMillis() - 2 * 24 * 3_600_000L
    fun state(rows: List<BodyRow>) =
        if (rows.isEmpty()) Usual.UNKNOWN
        else usual(rows.first().value, rows.drop(1).take(28).map { it.value })
    val heart = state(resting)
    val beats = state(variability)
    fun raised(rows: List<BodyRow>) =
        rows.isNotEmpty() && rows.first().time > recent && state(rows) == Usual.ABOVE
    return when {
        heart == Usual.ABOVE -> stringResource(R.string.body_heart_high)
        beats == Usual.BELOW -> stringResource(R.string.body_variability_low)
        raised(skin) -> stringResource(R.string.body_skin_high)
        raised(breathing) -> stringResource(R.string.body_breathing_high)
        heart == Usual.UNKNOWN && beats == Usual.UNKNOWN -> stringResource(R.string.body_learning)
        else -> stringResource(R.string.body_usual)
    }
}

@Composable
private fun Pair2(left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(GAP)) {
        left(Modifier.weight(1f).fillMaxHeight())
        right(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun Tile(
    modifier: Modifier,
    title: String,
    value: String?,
    unit: String,
    line: List<Double>,
    color: Color,
    none: String,
    note: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Card(modifier, onClick) {
        Quiet(title)
        if (value == null) {
            Number("–")
            Quiet(none)
        } else {
            Number(value, unit)
            note?.let { Quiet(it) }
            Spark(soften(line), color, Modifier.padding(top = 14.dp))
        }
    }
}

/** Reads the scale, or takes the weight by hand. */
@Composable
fun WeighDialog(library: Library, last: BodyRow?, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by library.settings.data.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var reading by remember { mutableStateOf<ScaleReading?>(null) }
    var found by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val permission = rememberPermission(PERMISSIONS_BLUETOOTH)
    val bluetooth = bluetoothOn()

    LaunchedEffect(permission.granted, bluetooth) {
        if (!permission.granted || !bluetooth) return@LaunchedEffect
        Scale(context, library.profile()).weigh(settings.scaleAddress).collect { event ->
            when (event) {
                is ScaleEvent.Found -> {
                    found = event.name
                    if (settings.scaleAddress == null)
                        library.settings.change {
                            it.copy(scaleAddress = event.address, scaleName = event.name)
                        }
                }
                is ScaleEvent.Weight ->
                    // Never let the flicker of stepping off replace the final value.
                    if (reading?.final != true || event.reading.final) {
                        reading = event.reading
                        text = String.format(Locale.getDefault(), "%.2f", event.reading.weightKg)
                    }
            }
        }
    }
    val value = numberOf(text, 20.0..350.0)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.weight)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    !permission.granted -> {
                        Quiet(stringResource(R.string.scale_permission))
                        Pill(stringResource(R.string.connect_scale), onClick = permission.ask)
                    }
                    !bluetooth -> Quiet(stringResource(R.string.scale_bluetooth_off))
                    reading?.final == true ->
                        Quiet(stringResource(R.string.scale_done, found ?: "RENPHO"))
                    reading != null -> Quiet(stringResource(R.string.scale_steady))
                    else -> Quiet(stringResource(R.string.scale_step))
                }
                OutlinedTextField(
                    text,
                    { text = it },
                    placeholder = { last?.let { Text(Format.decimal(it.value, 1)) } },
                    suffix = { Text(stringResource(R.string.kg)) },
                    singleLine = true,
                    textStyle = Type.number.copy(color = palette.text),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                reading?.bodyFat?.let {
                    Quiet(stringResource(R.string.scale_fat, Format.decimal(it, 1)))
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    saving = true
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val measured = reading?.takeIf {
                            it.final && kotlin.math.abs(it.weightKg - value!!) < 0.01
                        }
                        val origin = if (measured != null) "scale" else "hand"
                        library.store.putBody(
                            listOfNotNull(
                                BodyRow(BodyKind.WEIGHT.name, now, value!!, origin),
                                measured?.bodyFat?.let {
                                    BodyRow(BodyKind.BODY_FAT.name, now, it, origin)
                                },
                            )
                        )
                        library.settings.change {
                            it.copy(profile = it.profile.copy(weightKg = value))
                        }
                        // The scope of the dialog ends with it.
                        (context.applicationContext as KinoraApp).scope.launch {
                            HealthDoor(context).writeWeight(now, value)
                        }
                        onDone()
                    }
                },
                enabled = value != null && !saving,
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

private val VO2MAX_RANGES =
    listOf(R.string.months_3 to 91, R.string.year to 365, R.string.all_time to ALL_DAYS)

/** One value, explained: what it is, how sure, and from what. */
@Composable
fun Vo2maxScreen(library: Library, onBack: () -> Unit) {
    val workouts by remember { library.store.watchWorkouts() }.collectAsState(emptyList())
    val settings by library.settings.data.collectAsState()
    val line = remember(workouts) { vo2maxLine(workouts) }
    val now = line.lastOrNull()?.second
    val p = palette
    Page(stringResource(R.string.vo2max), onBack) {
        if (now == null) {
            Empty(
                stringResource(R.string.vo2max_missing),
                stringResource(R.string.vo2max_missing_hint),
            )
        } else {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.Bottom) {
                Text(Format.orNone(now.value), style = Type.huge)
                Text(
                    stringResource(
                        R.string.likely_between,
                        Format.orNone(now.low),
                        Format.orNone(now.high),
                    ),
                    Modifier.padding(start = 14.dp, bottom = 28.dp),
                )
            }
            if (line.size > 1) {
                val today = today()
                var days by rememberSaveable { mutableIntStateOf(365) }
                var marker by remember(days) { mutableStateOf<Int?>(null) }
                Choices(
                    VO2MAX_RANGES.map { stringResource(it.first) },
                    VO2MAX_RANGES.indexOfFirst { it.second == days },
                ) {
                    days = VO2MAX_RANGES[it].second
                }
                val from = today.minusDays(days - 1L)
                val shown = line.filter { !dateOf(it.first).isBefore(from) }
                Card(Modifier.fillMaxWidth()) {
                    if (shown.isEmpty()) {
                        Quiet(stringResource(R.string.vo2max_not_then))
                        return@Card
                    }
                    val (time, e) = shown.getOrNull(marker ?: -1) ?: shown.last()
                    CardTitle(
                        dateOf(time).let {
                            it.format(DateTimeFormatter.ofPattern(patternOf("d MMM", it)))
                        },
                        stringResource(
                            R.string.value_between,
                            Format.orNone(e.value),
                            Format.orNone(e.low),
                            Format.orNone(e.high),
                        ),
                    )
                    val low = minOf(now.low, shown.minOf { it.second.low }) - 1
                    val high = maxOf(now.high, shown.maxOf { it.second.high }) + 1
                    val points = shown.map { (at, e) ->
                        dateOf(at).toEpochDay().toDouble() to e.value
                    }
                    Chart(
                        listOf(Series(points, p.lake)),
                        Axis(low, high, axis(low, high)) { "${it.toInt()}" },
                        datesBelow(dateOf(shown.first().first), dateOf(shown.last().first)),
                        stringResource(
                            R.string.chart_from_to,
                            stringResource(R.string.vo2max),
                            Format.orNone(low),
                            Format.orNone(high),
                        ),
                        Modifier.padding(top = 10.dp),
                        marks = Marks.DOTS,
                        usual = now.low..now.high,
                        trend = points,
                        chosen = shown.lastIndex,
                        marker = marker,
                    ) {
                        marker = it
                    }
                    Quiet(stringResource(R.string.band_likely), Modifier.padding(top = 8.dp))
                }
            }
            Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(GAP)) {
                for ((metres, title) in
                    listOf(
                        5000.0 to stringResource(R.string.race_5),
                        10_000.0 to stringResource(R.string.race_10),
                    )) Card(Modifier.weight(1f)) {
                    Quiet(title)
                    val fast = (raceTime(now.high, metres) / 60).toInt()
                    val slow = kotlin.math.ceil(raceTime(now.low, metres) / 60).toInt()
                    Number("$fast–$slow", stringResource(R.string.min), small = true)
                    Quiet(stringResource(R.string.if_you_race))
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.how_worked_out), style = Type.title)
            Quiet(
                stringResource(R.string.vo2max_how),
                Modifier.padding(top = 6.dp),
            )
            Quiet(
                stringResource(R.string.vo2max_from),
                Modifier.padding(top = 10.dp),
            )
            if (settings.profile.maxHeartRate == null)
                Quiet(
                    stringResource(R.string.vo2max_max),
                    Modifier.padding(top = 10.dp),
                    palette.heart,
                )
        }
    }
}
