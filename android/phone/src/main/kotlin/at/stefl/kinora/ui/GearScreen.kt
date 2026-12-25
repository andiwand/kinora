package at.stefl.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.GearKind
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Wear
import at.stefl.kinora.core.lasts
import at.stefl.kinora.core.wearOf
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.GearRow
import at.stefl.kinora.shared.GearUse
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** So that what was typed survives a turn of the screen. */
private val GearSaver =
    listSaver<GearRow?, Any?>(
        {
            if (it == null) emptyList()
            else
                listOf(
                    it.id,
                    it.kind,
                    it.name,
                    it.since,
                    it.metresBefore,
                    it.limitKm,
                    it.sports,
                    it.retired,
                )
        },
        {
            GearRow(
                it[0] as String,
                it[1] as String,
                it[2] as String,
                it[3] as Long,
                it[4] as Double,
                it[5] as Int?,
                it[6] as String,
                it[7] as Boolean,
            )
        },
    )

/** Shoes and bikes: how far each has come, and whether shoes are near their usual end. */
@Composable
fun GearScreen(library: Library, onBack: () -> Unit) {
    val rows by remember { library.store.watchGear() }.collectAsState(null)
    val use by remember { library.store.watchGearUse() }.collectAsState(emptyList())
    var editing by rememberSaveable(stateSaver = GearSaver) { mutableStateOf<GearRow?>(null) }
    val all = rows ?: return
    fun new(kind: GearKind) {
        editing =
            GearRow(
                UUID.randomUUID().toString(),
                kind.name,
                "",
                LocalDate.now().toEpochDay(),
                // The first of its kind is used for everything it is made for.
                sports = if (kind == GearKind.BIKE) Sport.RIDE.name else Sport.RUN.name,
            )
    }
    Page(stringResource(R.string.gear), onBack) {
        for (row in all) {
            val own = use.firstOrNull { it.gear == row.id }
            Card(Modifier.fillMaxWidth(), { editing = row }) { GearLine(row, own, detail = true) }
        }
        if (all.isEmpty())
            Card(Modifier.fillMaxWidth()) { Quiet(stringResource(R.string.gear_hint)) }
        FlowRow(
            Modifier.padding(top = 4.dp),
            Arrangement.spacedBy(10.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Pill(stringResource(R.string.add_shoes), strong = true) { new(GearKind.RUNNING) }
            Pill(stringResource(R.string.add_bike)) { new(GearKind.BIKE) }
        }
        if (all.any { it.type != GearKind.BIKE })
            Quiet(stringResource(R.string.gear_guide), Modifier.padding(horizontal = 12.dp))
    }
    editing?.let { row ->
        GearDialog(library, row, all.any { it.id == row.id }) { editing = null }
    }
}

/** On the training page: what is in use, or how to begin. */
@Composable
fun GearCard(library: Library, onClick: () -> Unit) {
    val rows by remember { library.store.watchGear() }.collectAsState(null)
    val use by remember { library.store.watchGearUse() }.collectAsState(emptyList())
    val all = rows ?: return
    Card(Modifier.fillMaxWidth(), onClick) {
        CardTitle(stringResource(R.string.gear))
        val own = all.filter { !it.retired }
        if (own.isEmpty()) Quiet(stringResource(R.string.gear_hint), Modifier.padding(top = 4.dp))
        for (row in own.take(3)) {
            Spacer(Modifier.height(14.dp))
            GearLine(row, use.firstOrNull { it.gear == row.id }, detail = false)
        }
    }
}

fun metresOf(row: GearRow, use: GearUse?) = row.metresBefore + (use?.metres ?: 0.0)

@Composable
private fun GearLine(row: GearRow, use: GearUse?, detail: Boolean) {
    val metres = metresOf(row, use)
    val lasts = row.type.lasts(row.limitKm)
    val wear = wearOf(metres, lasts)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(
            row.name.ifEmpty { stringResource(row.type.label) },
            Modifier.weight(1f).padding(end = 12.dp),
            style = if (detail) Type.title else LocalTextStyle.current,
            color = if (row.retired) palette.quiet else palette.text,
        )
        Text(
            stringResource(R.string.km_whole, Format.count((metres / 1000).toInt())),
            style = if (detail) Type.numberSmall else Type.label,
        )
    }
    if (lasts != null && !row.retired)
        Progress(
            (metres / (lasts.last * 1000.0)).toFloat(),
            when (wear) {
                Wear.GOOD -> palette.lake
                Wear.LOOK -> palette.sun
                Wear.WORN -> palette.heart
            },
            palette.pale,
            Modifier.padding(top = 8.dp),
        )
    if (detail || (wear != Wear.GOOD && !row.retired))
        Quiet(
            when {
                row.retired -> stringResource(R.string.gear_retired)
                wear == Wear.WORN -> stringResource(R.string.gear_worn)
                wear == Wear.LOOK -> stringResource(R.string.gear_look)
                lasts != null && row.limitKm != null ->
                    stringResource(R.string.gear_limit, Format.count(lasts.last))
                lasts != null ->
                    stringResource(
                        R.string.gear_lasts,
                        Format.count(lasts.first),
                        Format.count(lasts.last),
                    )
                else ->
                    pluralStringResource(
                        R.plurals.gear_rides,
                        use?.workouts ?: 0,
                        use?.workouts ?: 0,
                    )
            },
            Modifier.padding(top = 8.dp),
        )
}

val GearKind.label: Int
    get() =
        when (this) {
            GearKind.RUNNING -> R.string.gear_running
            GearKind.RACING -> R.string.gear_racing
            GearKind.HIKING -> R.string.gear_hiking
            GearKind.BIKE -> R.string.gear_bike
        }

private val ANY_DISTANCE = 0.0..1_000_000.0

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GearDialog(library: Library, first: GearRow, known: Boolean, onDone: () -> Unit) {
    var edited by rememberSaveable(stateSaver = GearSaver) { mutableStateOf<GearRow?>(first) }
    val row = edited ?: first
    var before by rememberSaveable {
        mutableStateOf(
            if (first.metresBefore > 0) "${(first.metresBefore / 1000).roundToInt()}" else ""
        )
    }
    var limit by rememberSaveable { mutableStateOf(first.limitKm?.toString().orEmpty()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val valid = listOf(before, limit).all { it.isBlank() || numberOf(it, ANY_DISTANCE) != null }
    val scope = rememberCoroutineScope()
    val shoes = row.type != GearKind.BIKE
    AlertDialog(
        onDismissRequest = onDone,
        title = {
            Text(
                if (shoes) stringResource(R.string.gear_shoes)
                else stringResource(R.string.gear_bike)
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    row.name,
                    { edited = row.copy(name = it) },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.gear_name)) },
                    singleLine = true,
                )
                if (shoes)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (kind in GearKind.entries - GearKind.BIKE) FilterChip(
                            kind == row.type,
                            { edited = row.copy(kind = kind.name) },
                            { Text(stringResource(kind.label)) },
                        )
                    }
                Quiet(stringResource(R.string.gear_used_for))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (sport in row.type.sports) FilterChip(
                        sport in row.defaults,
                        {
                            val next =
                                if (sport in row.defaults) row.defaults - sport
                                else row.defaults + sport
                            edited = row.copy(sports = next.joinToString(" ") { it.name })
                        },
                        { Text(stringResource(sport.label)) },
                    )
                }
                Pill(
                    stringResource(
                        R.string.gear_since,
                        LocalDate.ofEpochDay(row.since)
                            .format(DateTimeFormatter.ofPattern("d MMM yyyy")),
                    )
                ) {
                    picking = true
                }
                Distance(stringResource(R.string.gear_before), before) { before = it }
                if (shoes) Distance(stringResource(R.string.gear_replace), limit) { limit = it }
                if (known) {
                    Toggle(stringResource(R.string.gear_no_longer), "", row.retired) {
                        edited = row.copy(retired = it)
                    }
                    TextButton({ removing = true }) {
                        Text(stringResource(R.string.gear_remove), color = palette.heart)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    scope.launch {
                        library.saveGear(
                            row.copy(
                                name = row.name.trim(),
                                metresBefore = (numberOf(before, ANY_DISTANCE) ?: 0.0) * 1000,
                                limitKm =
                                    numberOf(limit, ANY_DISTANCE)?.toInt()?.takeIf {
                                        shoes && it > 0
                                    },
                            )
                        )
                        onDone()
                    }
                },
                enabled = valid,
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
    if (removing)
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text(stringResource(R.string.gear_remove_question)) },
            text = { Text(stringResource(R.string.gear_remove_detail)) },
            confirmButton = {
                TextButton({
                    scope.launch {
                        library.removeGear(row.id)
                        onDone()
                    }
                }) {
                    Text(stringResource(R.string.gear_remove), color = palette.heart)
                }
            },
            dismissButton = {
                TextButton({ removing = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    if (picking) {
        val day = 24 * 3_600_000L
        // The picker speaks UTC, and so do days since 1970.
        val state = rememberDatePickerState(row.since * day)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { edited = row.copy(since = it / day) }
                    picking = false
                }) {
                    Text(stringResource(R.string.save))
                }
            },
        ) {
            DatePicker(state)
        }
    }
}

@Composable
private fun Distance(label: String, value: String, change: (String) -> Unit) =
    NumberField(label, value, ANY_DISTANCE, Modifier.fillMaxWidth(), change)

/** On the page of a workout: which shoes or bike it was, and a way to change it. */
@Composable
fun WorkoutGear(library: Library, workout: WorkoutRow) {
    val rows by remember { library.store.watchGear() }.collectAsState(emptyList())
    val use by remember { library.store.watchGearUse() }.collectAsState(emptyList())
    val fitting = rows.filter { workout.kind in it.type.sports }
    val own = rows.firstOrNull { it.id == workout.gear }
    var choosing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (fitting.isEmpty()) return
    Card(Modifier.fillMaxWidth(), { choosing = true }) {
        CardTitle(
            if (workout.kind == Sport.RIDE) stringResource(R.string.gear_bike)
            else stringResource(R.string.gear_shoes)
        )
        Spacer(Modifier.height(8.dp))
        if (own == null) Quiet(stringResource(R.string.gear_choose))
        else GearLine(own, use.firstOrNull { it.gear == own.id }, detail = false)
    }
    if (choosing)
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.gear_choose)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val none = stringResource(R.string.gear_none)
                    val choices =
                        fitting
                            .filter { !it.retired || it.id == workout.gear }
                            .map { it.id to it.name.ifEmpty { stringResource(it.type.label) } } +
                            ("" to none)
                    for ((id, name) in choices) Text(
                        name,
                        Modifier.fillMaxWidth()
                            .selectable(id == workout.gear.orEmpty(), role = Role.RadioButton) {
                                scope.launch { library.chooseGear(workout.id, id) }
                                choosing = false
                            }
                            .padding(vertical = 14.dp),
                        color = if (id == workout.gear.orEmpty()) palette.lake else palette.text,
                    )
                }
            },
            confirmButton = {
                TextButton({ choosing = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
}
