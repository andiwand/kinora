package at.stefl.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import at.stefl.kinora.Files
import at.stefl.kinora.R
import at.stefl.kinora.Weather
import at.stefl.kinora.core.Shifting
import at.stefl.kinora.core.SkyKind
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Target
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.core.kindOf
import at.stefl.kinora.core.sideOf
import at.stefl.kinora.core.stretches
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.RecordingRow
import at.stefl.kinora.shared.SettingsData
import at.stefl.kinora.shared.SurroundingsRow
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.ZONE_NAMES
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.nameOf
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.target
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val MAP_HEIGHT = 420
private const val OVERLAP = 72

@Composable
fun WorkoutScreen(library: Library, id: String, open: (Route) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val row by remember(id) { library.store.watchWorkout(id) }.collectKept(null)
    val settings by library.settings.data.collectAsState()
    val result by
        produceKept<WorkoutResult?>(null, id, row?.copy(title = null, gear = null)) {
            value = library.result(id)
        }
    val parts by
        produceKept(emptyList<RecordingRow>(), id, row) { value = library.store.recordingsOf(id) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var joining by rememberSaveable { mutableStateOf(false) }
    val neighbours by
        produceKept(emptyList<WorkoutRow>(), row) {
            value = row?.let { library.neighbours(it) }.orEmpty()
        }
    val before by
        produceKept(emptyList<WorkoutRow>(), row) {
            value = row?.let { library.before(it) }.orEmpty()
        }
    val stretches by produceKept(0, row) { value = library.stretchesOf(id).size }
    val routeless by
        produceKept(emptyList<Library.Routeless>(), row) { value = library.routeless(id) }
    val around by
        produceKept<SurroundingsRow?>(null, id, result, settings.askWeather) {
            val shown = row ?: return@produceKept
            value = library.surroundings(shown)
            val track = result?.track.orEmpty()
            if (!settings.askWeather || track.isEmpty()) return@produceKept
            if (value?.celsius != null && value?.place != null) return@produceKept
            val middle = track[track.size / 2]
            Weather.ask(context, shown, middle.latitude, middle.longitude)
            value = library.surroundings(shown)
        }
    val workout = row ?: return Box(Modifier.fillMaxSize().background(palette.background))
    val title = titleOf(workout)
    val withRoute = workout.shape.isNotEmpty()

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.verticalScroll(scroll)) {
            Box {
                if (withRoute)
                    RouteMap(
                        remember(result) {
                            result?.track.orEmpty().map { it.latitude to it.longitude }
                        },
                        settings.onlineMap,
                        Modifier.fillMaxWidth().height(MAP_HEIGHT.dp),
                        OVERLAP,
                        MapUse.STILL,
                    )
                if (withRoute)
                    Box(
                        Modifier.fillMaxWidth().height((MAP_HEIGHT - OVERLAP).dp).clickable(
                            interactionSource = null,
                            indication = null,
                            onClickLabel = stringResource(R.string.open_map),
                            role = Role.Button,
                        ) {
                            open(Route.Map(id))
                        }
                    ) {
                        // It says that there is more behind the map.
                        Box(
                            Modifier.align(Alignment.BottomStart)
                                .padding(start = EDGE, bottom = 12.dp)
                                .clip(CircleShape)
                                .background(palette.card.copy(alpha = 0.9f))
                                .padding(9.dp)
                        ) {
                            Icon(Icons.Whole, null, Modifier.size(20.dp), palette.text)
                        }
                    }
                Column(
                    Modifier.then(
                            if (withRoute) Modifier.padding(top = (MAP_HEIGHT - OVERLAP + 20).dp)
                            else Modifier.statusBarsPadding().padding(top = 64.dp)
                        )
                        .padding(horizontal = EDGE)
                        .navigationBarsPadding(),
                    Arrangement.spacedBy(GAP),
                ) {
                    Summary(workout, title, around)
                    result?.let { r ->
                        More(workout, r)
                        if (r.laps.isNotEmpty()) Laps(r, workout.kind, settings)
                        if (r.splits.size > 1) Splits(r, workout.kind)
                        BesideUsual(workout, before) { open(Route.Curve(id, it)) }
                        Curves(library, workout, r) { open(Route.Curve(id, it)) }
                        if (r.zonesMs.sum() > 0) Zones(r)
                        r.shifting?.let { GearTimes(it) }
                        around?.takeIf { it.celsius != null }?.let { Sky(it) }
                        WorkoutGear(library, workout)
                        Origin(r, parts, routeless)
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        TopFade(scroll)
        Row(
            Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Box(Modifier.clip(CircleShape).background(palette.card.copy(alpha = 0.9f))) {
                IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.clip(CircleShape).background(palette.card.copy(alpha = 0.9f))) {
                IconButton(Icons.Share, stringResource(R.string.share)) { open(Route.Share(id)) }
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(CircleShape).background(palette.card.copy(alpha = 0.9f))) {
                IconButton(Icons.More, stringResource(R.string.more)) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(
                        { Text(stringResource(R.string.edit)) },
                        {
                            menu = false
                            editing = true
                        },
                    )
                    if (withRoute)
                        DropdownMenuItem(
                            { Text(stringResource(R.string.share_gpx)) },
                            {
                                menu = false
                                scope.launch {
                                    Files.shareGpx(context, workout, title)
                                        ?.let(context::startActivity)
                                }
                            },
                        )
                    if (neighbours.isNotEmpty())
                        DropdownMenuItem(
                            { Text(stringResource(R.string.join)) },
                            {
                                menu = false
                                joining = true
                            },
                        )
                    if (stretches > 1)
                        DropdownMenuItem(
                            { Text(stringResource(R.string.take_apart)) },
                            {
                                menu = false
                                scope.launch { library.takeApart(id) }
                            },
                        )
                    DropdownMenuItem(
                        { Text(stringResource(R.string.delete), color = palette.heart) },
                        {
                            menu = false
                            deleting = true
                        },
                    )
                }
            }
        }
    }
    if (editing) Edit(library, workout, title, routeless.isNotEmpty()) { editing = false }
    if (joining)
        AlertDialog(
            onDismissRequest = { joining = false },
            title = { Text(stringResource(R.string.join)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Quiet(stringResource(R.string.join_hint))
                    for (other in neighbours) Column(
                        Modifier.fillMaxWidth()
                            .clickable {
                                joining = false
                                scope.launch { library.join(id, other.id) }
                            }
                            .padding(vertical = 12.dp)
                    ) {
                        Text(titleOf(other))
                        Quiet(
                            clockOf(other.startedAt / 60_000) +
                                ", " +
                                Format.clock(other.durationMs)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton({ joining = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    if (deleting)
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_question)) },
            text = { Text(stringResource(R.string.delete_detail)) },
            confirmButton = {
                TextButton({
                    deleting = false
                    scope.launch {
                        library.delete(id)
                        onBack()
                    }
                }) {
                    Text(stringResource(R.string.delete), color = palette.heart)
                }
            },
            dismissButton = {
                TextButton({ deleting = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
}

@Composable
private fun Summary(row: WorkoutRow, title: String, around: SurroundingsRow?) {
    val start = Instant.ofEpochMilli(row.startedAt).atZone(ZoneId.systemDefault())
    Card(Modifier.fillMaxWidth()) {
        Quiet(
            start.format(
                DateTimeFormatter.ofPattern(
                    patternOf("EEEE d MMMM", start.toLocalDate()) + ", H:mm"
                )
            )
        )
        Text(title, style = Type.sentence)
        around?.let {
            val line =
                listOfNotNull(
                    it.place,
                    it.celsius?.let { c -> stringResource(R.string.degrees, c.roundToInt()) },
                    it.code?.let(::kindOf)?.let { kind -> skyName(kind).lowercase() },
                )
            if (line.isNotEmpty()) Quiet(line.joinToString(", "), Modifier.padding(top = 2.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.SpaceBetween) {
            if (row.metres > 0) Value(Format.kilometres(row.metres), stringResource(R.string.km))
            Value(Format.clock(row.movingMs), stringResource(R.string.moving))
            val speed = row.speed
            if (speed != null) {
                if (row.kind.onFoot) Value(Format.pace(speed), stringResource(R.string.per_km))
                else Value(Format.speed(speed), stringResource(R.string.kmh))
            } else row.heartRate?.let { Value("$it", stringResource(R.string.bpm)) }
        }
    }
}

/** The weather in the middle of the workout. */
@Composable
private fun Sky(row: SurroundingsRow) {
    Card(Modifier.fillMaxWidth()) {
        CardTitle(
            stringResource(R.string.weather),
            row.code?.let(::kindOf)?.let { skyName(it) }.orEmpty(),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            for ((value, unit, name) in
                listOf(
                    Triple(row.celsius, R.string.celsius, R.string.air),
                    Triple(row.feelsLike, R.string.celsius, R.string.feels_like),
                    Triple(row.wind?.times(3.6), R.string.kmh, R.string.wind),
                    Triple(row.humidity, R.string.percent, R.string.humidity),
                )) if (value != null)
                Column(Modifier.weight(1f)) {
                    Quiet(stringResource(name))
                    Text("${value.roundToInt()} ${stringResource(unit)}", style = Type.title)
                }
        }
        if (row.origin == Weather.ORIGIN)
            Quiet(stringResource(R.string.weather_from), Modifier.padding(top = 10.dp))
    }
}

@Composable
internal fun skyName(kind: SkyKind) =
    stringResource(
        when (kind) {
            SkyKind.CLEAR -> R.string.sky_clear
            SkyKind.PARTLY -> R.string.sky_partly
            SkyKind.CLOUDY -> R.string.sky_cloudy
            SkyKind.FOG -> R.string.sky_fog
            SkyKind.DRIZZLE -> R.string.sky_drizzle
            SkyKind.RAIN -> R.string.sky_rain
            SkyKind.SLEET -> R.string.sky_sleet
            SkyKind.SNOW -> R.string.sky_snow
            SkyKind.THUNDER -> R.string.sky_thunder
        }
    )

/** The laps, or the steps of the plan with what was wanted. */
@Composable
private fun Laps(result: WorkoutResult, sport: Sport, settings: SettingsData) {
    val resources = LocalResources.current
    val max = settings.profile.maxHeartRateOr(LocalDate.now().year)
    Card(Modifier.fillMaxWidth()) {
        val planned = result.laps.any { it.planned != null }
        CardTitle(
            stringResource(if (planned) R.string.steps_of_plan else R.string.laps),
            stringResource(if (sport.onFoot) R.string.per_km else R.string.kmh),
        )
        result.laps.forEachIndexed { i, lap ->
            val placed = lap.planned
            val target = placed?.step?.target
            val bySpeed = target is Target.Speed
            val side = target?.let { sideOf(it, lap.speed, lap.heartRate, max) }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            placed != null -> resources.nameOf(placed)
                            planned -> stringResource(R.string.after_steps)
                            else -> stringResource(R.string.lap_number, i + 1)
                        }
                    )
                    Quiet(
                        listOfNotNull(
                                if (lap.distance > 20)
                                    stringResource(
                                        R.string.km_value,
                                        Format.kilometres(lap.distance),
                                    )
                                else null,
                                Format.clock(lap.timeMs),
                                lap.heartRate?.let { "$it " + stringResource(R.string.bpm) },
                            )
                            .joinToString(", ")
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        if (sport.onFoot) Format.pace(lap.speed) else Format.speed(lap.speed),
                        style = Type.numberSmall,
                    )
                    if (target != null)
                        Quiet(
                            stringResource(
                                when (side) {
                                    null -> R.string.wanted
                                    0 -> R.string.wanted_met
                                    -1 ->
                                        if (bySpeed) R.string.wanted_slower
                                        else R.string.wanted_below
                                    else ->
                                        if (bySpeed) R.string.wanted_faster
                                        else R.string.wanted_above
                                },
                                resources.target(target),
                            )
                        )
                }
            }
        }
    }
}

@Composable
private fun Value(value: String, label: String) = Column {
    Text(value, style = Type.number)
    Quiet(label)
}

@Composable
private fun More(row: WorkoutRow, result: WorkoutResult) {
    val values =
        listOfNotNull(
            row.heartRate?.let { "$it" to stringResource(R.string.bpm_average) },
            row.highestHeartRate?.let { "$it" to stringResource(R.string.bpm_highest) },
            row.climbed?.let { "${it.roundToInt()} m" to stringResource(R.string.climbed) },
            row.energy?.let { Format.orNone(it) to stringResource(R.string.kcal_estimated) },
            row.load?.let { "${it.roundToInt()}" to stringResource(R.string.load) },
            result.steps
                ?.takeIf { it > 0 && result.movingMs > 0 }
                ?.let {
                    "${(it / (result.movingMs / 60_000.0)).roundToInt()}" to
                        stringResource(R.string.cadence)
                },
            row.best1k?.let { Format.clock(it) to stringResource(R.string.fastest_km) },
            result.durationMs
                .takeIf { it - result.movingMs > 60_000 }
                ?.let { Format.clock(it) to stringResource(R.string.with_breaks) },
        )
    if (values.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        for ((i, line) in values.chunked(2).withIndex()) Row(
            Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else 12.dp)
        ) {
            for ((value, label) in line) Column(Modifier.weight(1f)) {
                Text(value, style = Type.numberSmall)
                Quiet(label)
            }
            if (line.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Splits(result: WorkoutResult, sport: Sport) {
    val whole = result.splits.filter { it.distance >= 999 }
    if (whole.isEmpty()) return
    val fastest = whole.minOf { it.pace }
    val slowest = whole.maxOf { it.pace }
    Card(Modifier.fillMaxWidth()) {
        CardTitle(
            stringResource(R.string.kilometres),
            if (sport.onFoot) stringResource(R.string.per_km) else stringResource(R.string.kmh),
        )
        Spacer(Modifier.height(6.dp))
        for (split in whole) {
            val part =
                if (slowest > fastest) 1 - 0.45 * (split.pace - fastest) / (slowest - fastest)
                else 1.0
            BarRow(
                "${split.number}",
                if (sport.onFoot) Format.clock((split.pace * 1000).toLong())
                else Format.speed(1000 / split.pace),
                part.toFloat(),
                if (split.pace == fastest) palette.sun else palette.shallow,
                22.dp,
            )
        }
    }
}

/** All curves share one line to drag along the workout. A tap opens one large. */
@Composable
private fun Curves(
    library: Library,
    row: WorkoutRow,
    result: WorkoutResult,
    open: (Metric) -> Unit,
) {
    val metrics = remember(row, result) { metricsOf(row, result) }
    if (metrics.isEmpty()) return
    var marker by remember { mutableStateOf<Float?>(null) }
    val zones = heartZones(library, row.startedAt)
    val moments = result.moments
    val at = marker?.let { moments.getOrNull((it * (moments.size - 1)).roundToInt()) }
    Quiet(
        when {
            at == null -> stringResource(R.string.drag_hint)
            result.distance > 200 -> stringResource(R.string.at_km, Format.kilometres(at.distance))
            else -> Format.clock(at.timeMs)
        },
        Modifier.padding(horizontal = 12.dp).padding(top = 6.dp),
    )
    for (metric in metrics) {
        val values = remember(result, metric) { moments.map(metric::of) }
        val axis = remember(result, metric) { metric.axisOf(values.filterNotNull(), wide = false) }
        Card(
            Modifier.fillMaxWidth().pointerInput(moments) {
                val edge = 21.dp.toPx()
                fun place(x: Float) = ((x - edge) / (size.width - 2 * edge)).coerceIn(0f, 1f)
                detectHorizontalDragGestures({ marker = place(it.x) }) { change, _ ->
                    marker = place(change.position.x)
                    change.consume()
                }
            },
            { open(metric) },
        ) {
            val whole = metric.of(row)
            CardTitle(
                stringResource(metric.title),
                when {
                    at != null ->
                        metric.of(at)?.let { "${metric.text(it)} ${stringResource(metric.unit)}" }
                            ?: Format.NONE
                    metric == Metric.ELEVATION ->
                        stringResource(R.string.climbed_m, (result.climbed ?: 0.0).roundToInt())
                    whole != null ->
                        stringResource(R.string.average_of, metric.text(whole) + metric.suffix)
                    else -> ""
                },
            )
            Curve(
                values,
                metric.color,
                Modifier.padding(top = 6.dp),
                marker = marker,
                low = axis.low,
                high = axis.high,
                upsideDown = metric.upsideDown,
                bands = zones.takeIf { metric == Metric.HEART },
            )
        }
    }
}

@Composable
private fun Zones(result: WorkoutResult) {
    val longest = result.zonesMs.max().coerceAtLeast(1)
    Card(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.time_in_zones))
        Spacer(Modifier.height(6.dp))
        result.zonesMs.forEachIndexed { i, ms ->
            BarRow(
                stringResource(ZONE_NAMES[i]),
                Format.clock(ms),
                ms.toFloat() / longest,
                palette.zones[i],
                82.dp,
            )
        }
    }
}

/** How long in each gear, and how often it was changed. */
@Composable
private fun GearTimes(shifting: Shifting) {
    val shifts = shifting.rearShifts + shifting.frontShifts
    Card(Modifier.fillMaxWidth()) {
        CardTitle(
            stringResource(R.string.gear_times),
            pluralStringResource(R.plurals.shifts, shifts, shifts),
        )
        for ((times, name) in
            listOf(
                // One chainring alone says nothing.
                shifting.frontMs.takeIf { it.size > 1 }.orEmpty() to R.string.chainring,
                shifting.rearMs to R.string.cog,
            )) {
            if (times.isEmpty()) continue
            Spacer(Modifier.height(6.dp))
            val longest = times.values.max().coerceAtLeast(1)
            for ((gear, ms) in times) BarRow(
                stringResource(name, gear),
                Format.clock(ms),
                ms.toFloat() / longest,
                if (ms == longest) palette.sun else palette.shallow,
                96.dp,
            )
        }
        Quiet(
            listOfNotNull(
                    if (shifting.rearMs.isEmpty()) null else stringResource(R.string.cog_hint),
                    shifting.battery?.let { stringResource(R.string.shifter_battery_after, it) },
                )
                .joinToString(" "),
            Modifier.padding(top = 8.dp),
        )
    }
}

/** Every number says which sensor it came from. */
@Composable
private fun Origin(
    result: WorkoutResult,
    parts: List<RecordingRow>,
    routeless: List<Library.Routeless>,
) {
    val recordedParts = parts.filter { !it.info().noticed }
    val noticed =
        if (recordedParts.size == parts.size) null
        else if (recordedParts.isEmpty()) stringResource(R.string.origin_noticed)
        else stringResource(R.string.origin_noticed_part)
    // The step counter gives a distance to what was noticed. Anything else was typed in.
    val typed =
        if (routeless.any { it.metres != null && it.parts.none { p -> p.info().noticed } })
            stringResource(R.string.origin_typed)
        else null
    if (recordedParts.isEmpty())
        return Quiet(noticed.orEmpty(), Modifier.padding(horizontal = 12.dp))
    val names =
        recordedParts.mapNotNull { Source.of(it.source[0]) }.distinct().map { sourceName(it) }
    val heart =
        result.heartRateSource?.let { stringResource(R.string.origin_heart, sourceName(it)) }
    val recorded =
        if (names.isEmpty()) null
        else
            stringResource(
                R.string.origin_recorded,
                names.joinToString(stringResource(R.string.origin_and)),
            )
    // One after the other, nothing was combined.
    val apart =
        stretches(recordedParts) { it.startedAt..it.startedAt + it.durationMs }.all { it.size == 1 }
    val track =
        when {
            result.track.isEmpty() -> null
            recordedParts.distinctBy { it.source }.size > 1 && !apart ->
                stringResource(R.string.origin_combined)
            else -> stringResource(R.string.origin_corrected)
        }
    Quiet(
        listOfNotNull(recorded, heart, track, noticed, typed).joinToString(" "),
        Modifier.padding(horizontal = 12.dp),
    )
}

@Composable
private fun sourceName(source: Source) =
    when (source) {
        Source.STRAP -> stringResource(R.string.source_strap)
        Source.WATCH -> stringResource(R.string.source_watch)
        Source.PHONE -> stringResource(R.string.source_phone)
        Source.IMPORT -> stringResource(R.string.source_import)
    }

@Composable
private fun Edit(
    library: Library,
    row: WorkoutRow,
    title: String,
    // Without a route the user may know the distance better.
    typed: Boolean,
    onDone: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(row.title.orEmpty()) }
    var sport by rememberSaveable { mutableStateOf(row.kind) }
    val before = if (row.metres > 0) "${(row.metres / 10).roundToInt() / 100.0}" else ""
    var far by rememberSaveable { mutableStateOf(before) }
    val km = numberOf(far, 0.0..1000.0)
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.edit)) },
        text = {
            Column {
                OutlinedTextField(
                    name,
                    { name = it },
                    placeholder = { Text(title) },
                    label = { Text(stringResource(R.string.title)) },
                    singleLine = true,
                )
                if (typed)
                    NumberField(
                        stringResource(R.string.distance_km),
                        far,
                        0.0..1000.0,
                        Modifier.padding(top = 8.dp),
                    ) {
                        far = it
                    }
                Row(
                    Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                    Arrangement.spacedBy(8.dp),
                ) {
                    for (choice in Sport.entries) FilterChip(
                        choice == sport,
                        { sport = choice },
                        { Text(stringResource(choice.label)) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    scope.launch {
                        // Unchanged, it keeps the metres that were rounded away.
                        val metres = if (typed && far != before) (km ?: 0.0) * 1000 else null
                        library.rename(row.id, name, sport, metres)
                        onDone()
                    }
                },
                enabled = !typed || far.isBlank() || km != null,
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}
