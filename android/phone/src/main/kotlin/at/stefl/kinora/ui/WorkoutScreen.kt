package at.stefl.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import at.stefl.kinora.Files
import at.stefl.kinora.R
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.RecordingRow
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.ZONE_NAMES
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.palette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val MAP_HEIGHT = 420
private const val OVERLAP = 72

@Composable
fun WorkoutScreen(library: Library, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val row by remember(id) { library.store.watchWorkout(id) }.collectAsState(null)
    val settings by library.settings.data.collectAsState()
    val result by
        produceState<WorkoutResult?>(null, id, row?.copy(title = null, gear = null)) {
            value = library.result(id)
        }
    val parts by
        produceState(emptyList<RecordingRow>(), id, row) { value = library.store.recordingsOf(id) }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }
    val neighbours by
        produceState(emptyList<WorkoutRow>(), row) {
            value = row?.let { library.neighbours(it) }.orEmpty()
        }
    val stretches by produceState(0, row) { value = library.stretchesOf(id).size }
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
                    )
                Column(
                    Modifier.then(
                            if (withRoute) Modifier.padding(top = (MAP_HEIGHT - OVERLAP + 20).dp)
                            else Modifier.statusBarsPadding().padding(top = 64.dp)
                        )
                        .padding(horizontal = EDGE)
                        .navigationBarsPadding(),
                    Arrangement.spacedBy(GAP),
                ) {
                    Summary(workout, title)
                    result?.let { r ->
                        More(workout, r)
                        if (r.splits.size > 1) Splits(r, workout.kind)
                        Curves(r, workout.kind)
                        if (r.zonesMs.sum() > 0) Zones(r)
                        WorkoutGear(library, workout)
                        Origin(r, parts)
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        TopFade(scroll)
        Row(
            Modifier.statusBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.SpaceBetween,
        ) {
            Box(Modifier.clip(CircleShape).background(palette.card.copy(alpha = 0.9f))) {
                IconButton(Icons.Back, stringResource(R.string.back), onClick = onBack)
            }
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
    if (editing) Edit(library, workout, title) { editing = false }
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
private fun Summary(row: WorkoutRow, title: String) {
    val start = Instant.ofEpochMilli(row.startedAt).atZone(ZoneId.systemDefault())
    Card(Modifier.fillMaxWidth()) {
        Quiet(start.format(DateTimeFormatter.ofPattern("EEEE d MMMM, H:mm")))
        Text(title, style = Type.sentence)
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.SpaceBetween) {
            if (row.metres > 0) Value(Format.kilometres(row.metres), stringResource(R.string.km))
            Value(Format.clock(row.movingMs), stringResource(R.string.moving))
            if (row.metres > 0 && row.movingMs > 0) {
                val speed = row.metres / (row.movingMs / 1000.0)
                if (row.kind.onFoot) Value(Format.pace(speed), stringResource(R.string.per_km))
                else Value(Format.speed(speed), stringResource(R.string.kmh))
            } else row.heartRate?.let { Value("$it", stringResource(R.string.bpm)) }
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
            row.energy?.let { Format.orNone(it) to stringResource(R.string.kcal) },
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

/** All curves share one line to drag along the workout. */
@Composable
private fun Curves(result: WorkoutResult, sport: Sport) {
    var marker by remember { mutableStateOf<Float?>(null) }
    val moments = result.moments
    val hasSpeed = moments.count { it.speed != null } > 10
    val hasHeart = moments.count { it.heartRate != null } > 10
    val hasHeight = moments.count { it.altitude != null } > 10
    if (!hasSpeed && !hasHeart) return
    Card(
        Modifier.fillMaxWidth().pointerInput(moments) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val edge = 21.dp.toPx()
                fun place(x: Float) = ((x - edge) / (size.width - 2 * edge)).coerceIn(0f, 1f)
                marker = place(down.position.x)
                horizontalDrag(down.id) {
                    marker = place(it.position.x)
                    it.consume()
                }
            }
        }
    ) {
        if (hasSpeed) {
            // Standing would press everything else flat.
            val usual = result.averageSpeed
            CardTitle(
                if (sport.onFoot) stringResource(R.string.pace) else stringResource(R.string.speed),
                if (sport.onFoot) stringResource(R.string.average_of, Format.pace(usual))
                else stringResource(R.string.average_kmh, Format.speed(usual)),
            )
            Curve(
                moments.map { it.speed },
                palette.lake,
                Modifier.padding(top = 6.dp, bottom = 14.dp),
                marker = marker,
                low = usual * 0.5,
                high = usual * 1.4,
            )
        }
        if (hasHeart) {
            CardTitle(
                stringResource(R.string.heart_rate),
                stringResource(R.string.average_of, "${result.averageHeartRate ?: "–"}"),
            )
            Curve(
                moments.map { it.heartRate },
                palette.heart,
                Modifier.padding(top = 6.dp, bottom = 14.dp),
                marker = marker,
            )
        }
        if (hasHeight) {
            val heights = moments.mapNotNull { it.altitude }
            CardTitle(
                stringResource(R.string.elevation),
                stringResource(R.string.climbed_m, (result.climbed ?: 0.0).roundToInt()),
            )
            // A flat run looks flat.
            Curve(
                moments.map { it.altitude },
                palette.moss,
                Modifier.padding(top = 6.dp),
                marker = marker,
                low = heights.min(),
                high = maxOf(heights.max(), heights.min() + 30),
            )
        }
        val at = marker?.let { moments.getOrNull((it * (moments.size - 1)).roundToInt()) }
        Quiet(
            if (at == null) stringResource(R.string.drag_hint)
            else
                listOfNotNull(
                        if (hasSpeed)
                            stringResource(R.string.km_value, Format.kilometres(at.distance))
                        else Format.clock(at.timeMs),
                        at.speed?.let {
                            if (sport.onFoot) stringResource(R.string.per_km_value, Format.pace(it))
                            else stringResource(R.string.kmh_value, Format.speed(it))
                        },
                        at.heartRate?.let { stringResource(R.string.bpm_value, it.roundToInt()) },
                        at.altitude?.let { stringResource(R.string.m_value, it.roundToInt()) },
                    )
                    .joinToString(", "),
            Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
        )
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

/** Every number says which sensor it came from. */
@Composable
private fun Origin(result: WorkoutResult, parts: List<RecordingRow>) {
    if (parts.isNotEmpty() && parts.all { it.info().noticed })
        return Quiet(
            stringResource(R.string.origin_noticed),
            Modifier.padding(horizontal = 12.dp),
        )
    val names = parts.mapNotNull { Source.of(it.source[0]) }.distinct().map { sourceName(it) }
    val heart =
        result.heartRateSource?.let { stringResource(R.string.origin_heart, sourceName(it)) }
    val recorded =
        if (names.isEmpty()) null
        else
            stringResource(
                R.string.origin_recorded,
                names.joinToString(stringResource(R.string.origin_and)),
            )
    val track =
        when {
            result.track.isEmpty() -> null
            parts.distinctBy { it.source }.size > 1 -> stringResource(R.string.origin_combined)
            else -> stringResource(R.string.origin_corrected)
        }
    Quiet(
        listOfNotNull(recorded, heart, track).joinToString(" "),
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
private fun Edit(library: Library, row: WorkoutRow, title: String, onDone: () -> Unit) {
    var name by remember { mutableStateOf(row.title.orEmpty()) }
    var sport by remember { mutableStateOf(row.kind) }
    // Without a route the user may know the distance better.
    val typed = row.shape.isEmpty()
    var far by remember {
        mutableStateOf(if (row.metres > 0) "${(row.metres / 10).roundToInt() / 100.0}" else "")
    }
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
                    OutlinedTextField(
                        far,
                        { far = it },
                        Modifier.padding(top = 8.dp),
                        label = { Text(stringResource(R.string.distance_km)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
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
            TextButton({
                scope.launch {
                    val km = far.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..2000.0 }
                    library.rename(
                        row.id,
                        name,
                        sport,
                        if (typed && km != null) km * 1000 else null,
                    )
                    onDone()
                }
            }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}
