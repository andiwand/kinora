package at.stefl.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Block
import at.stefl.kinora.core.PlanException
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Step
import at.stefl.kinora.core.StepKind
import at.stefl.kinora.core.Target
import at.stefl.kinora.core.readSteps
import at.stefl.kinora.core.writeSteps
import at.stefl.kinora.core.writeWorkout
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.summary
import at.stefl.kinora.shared.workoutOf

private enum class Aim {
    NONE,
    PACE,
    ZONE,
}

/** Puts a workout together: at one pace, intervals, or as text for everything else. */
@Composable
fun MakeScreen(library: Library, sport: Sport, old: String?, onBack: () -> Unit) {
    val settings by library.settings.data.collectAsState()
    val before = remember(old) { old?.let(::workoutOf) }
    var name by rememberSaveable { mutableStateOf(before?.title.orEmpty()) }
    // What is there already is shown as text, which can say everything.
    var way by rememberSaveable { mutableIntStateOf(if (before == null) 1 else 2) }
    var text by rememberSaveable {
        mutableStateOf(before?.let { writeSteps(it.blocks) }.orEmpty())
    }
    var warm by rememberSaveable { mutableIntStateOf(10) }
    var times by rememberSaveable { mutableIntStateOf(5) }
    var byWay by rememberSaveable { mutableStateOf(true) }
    var metres by rememberSaveable { mutableIntStateOf(800) }
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var rest by rememberSaveable { mutableIntStateOf(120) }
    var cool by rememberSaveable { mutableIntStateOf(10) }
    var aim by rememberSaveable { mutableStateOf(if (sport.onFoot) Aim.PACE else Aim.ZONE) }
    var pace by rememberSaveable { mutableIntStateOf(300) }
    var zone by rememberSaveable { mutableIntStateOf(4) }

    val target =
        when (aim) {
            Aim.NONE -> null
            Aim.PACE -> Target.Speed(1000.0 / (pace + 5), 1000.0 / (pace - 5))
            Aim.ZONE -> Target.Zone(zone, zone)
        }
    fun lasting(kind: StepKind, minutes: Int) =
        if (minutes == 0) emptyList()
        else listOf(Block(1, listOf(Step(kind, timeMs = minutes * 60_000L))))
    val amount =
        if (byWay) Step(StepKind.WORK, metres = metres.toDouble(), target = target)
        else Step(StepKind.WORK, timeMs = minutes * 60_000L, target = target)
    val blocks =
        when (way) {
            0 -> listOf(Block(1, listOf(Step(StepKind.WORK, target = target))))
            1 ->
                lasting(StepKind.WARM_UP, warm) +
                    Block(
                        times,
                        listOf(amount) +
                            if (rest == 0) emptyList()
                            else listOf(Step(StepKind.REST, timeMs = rest * 1000L)),
                    ) +
                    lasting(StepKind.COOL_DOWN, cool)
            else ->
                try {
                    readSteps(text)
                } catch (_: PlanException) {
                    null
                }
        }
    val title =
        name.trim().ifEmpty {
            stringResource(if (way == 0) R.string.steady_name else R.string.intervals_name)
        }
    val workout = blocks?.takeIf { it.isNotEmpty() }?.let { PlannedWorkout(title, sport, it) }

    fun save(usually: Boolean) {
        val line = writeWorkout(workout ?: return)
        library.settings.change {
            it.copy(
                workouts =
                    it.workouts
                        .map { w -> if (w == old) line else w }
                        .let { all ->
                            if (line in all) all else all + line
                        },
                usualWorkout =
                    if (usually) line else it.usualWorkout?.takeIf { w -> w != old && w != line },
            )
        }
        onBack()
    }

    Page(stringResource(R.string.make_workout), onBack) {
        Card(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                name,
                { name = it.take(60).replace('|', '/') },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.workout_name)) },
                placeholder = { Text(title) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Choices(
                listOf(
                    stringResource(R.string.way_steady),
                    stringResource(R.string.way_intervals),
                    stringResource(R.string.way_text),
                ),
                way,
                Modifier.padding(top = 14.dp),
            ) {
                // Goes on with what was put together so far.
                if (it == 2 && blocks != null) text = writeSteps(blocks)
                way = it
            }
        }
        if (way == 1)
            Card(Modifier.fillMaxWidth()) {
                Stepper(stringResource(R.string.warm_up_min), warm, 5, 0..60) { warm = it }
                Stepper(stringResource(R.string.repeats), times, 1, 1..40) { times = it }
                Choices(
                    listOf(stringResource(R.string.by_metres), stringResource(R.string.by_minutes)),
                    if (byWay) 0 else 1,
                    Modifier.padding(vertical = 8.dp),
                ) {
                    byWay = it == 0
                    if (!byWay && minutes == 30) minutes = 4
                }
                if (byWay)
                    Stepper(
                        stringResource(R.string.each_metres),
                        metres,
                        if (metres >= 2000) 500 else if (metres >= 400) 100 else 50,
                        50..20_000,
                    ) {
                        metres = it
                    }
                else
                    Stepper(stringResource(R.string.each_minutes), minutes, 1, 1..120) {
                        minutes = it
                    }
                Stepper(
                    stringResource(R.string.rest_between),
                    rest,
                    if (rest >= 180) 60 else 15,
                    0..1200,
                    Format.clock(rest * 1000L),
                ) {
                    rest = it
                }
                Stepper(stringResource(R.string.cool_down_min), cool, 5, 0..60) { cool = it }
            }
        if (way == 2)
            Card(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    text,
                    { text = it.replace('\n', ' ').take(500) },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.steps_text)) },
                    isError = text.isNotBlank() && blocks == null,
                    minLines = 3,
                )
                Quiet(stringResource(R.string.steps_text_hint), Modifier.padding(top = 8.dp))
            }
        else
            Card(Modifier.fillMaxWidth()) {
                CardTitle(stringResource(R.string.aim))
                val names =
                    listOf(
                        Aim.PACE to R.string.pace,
                        Aim.ZONE to R.string.aim_zone,
                        Aim.NONE to R.string.aim_none,
                    )
                Choices(
                    names.map { stringResource(it.second) },
                    names.indexOfFirst { it.first == aim },
                    Modifier.padding(top = 10.dp),
                ) {
                    aim = names[it].first
                }
                if (aim == Aim.PACE)
                    Stepper(
                        stringResource(R.string.aim_pace),
                        pace,
                        5,
                        150..900,
                        Format.clock(pace * 1000L),
                    ) {
                        pace = it
                    }
                if (aim == Aim.ZONE)
                    FlowRow(
                        Modifier.padding(top = 8.dp),
                        Arrangement.spacedBy(8.dp),
                    ) {
                        for (i in 1..5) FilterChip(zone == i, { zone = i }, { Text("$i") })
                    }
            }
        if (workout != null)
            Card(Modifier.fillMaxWidth()) {
                CardTitle(title)
                Quiet(LocalResources.current.summary(workout))
            }
        Pill(stringResource(R.string.save), Modifier.fillMaxWidth(), strong = workout != null) {
            save(usually = false)
        }
        Pill(stringResource(R.string.save_usual), Modifier.fillMaxWidth()) { save(usually = true) }
        if (old != null && old in settings.workouts)
            Pill(stringResource(R.string.remove), Modifier.fillMaxWidth()) {
                library.settings.change {
                    it.copy(
                        workouts = it.workouts - old,
                        usualWorkout = it.usualWorkout?.takeIf { w -> w != old },
                    )
                }
                onBack()
            }
    }
}
