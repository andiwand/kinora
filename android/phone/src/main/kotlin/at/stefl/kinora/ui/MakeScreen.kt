package at.stefl.kinora.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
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
import at.stefl.kinora.core.Aim
import at.stefl.kinora.core.Block
import at.stefl.kinora.core.Intervals
import at.stefl.kinora.core.PlanException
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Step
import at.stefl.kinora.core.StepKind
import at.stefl.kinora.core.readSteps
import at.stefl.kinora.core.writeSteps
import at.stefl.kinora.core.writeWorkout
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.summary
import at.stefl.kinora.shared.workoutOf

/** Puts a workout together: at one pace, intervals, or as text for everything else. */
@Composable
fun MakeScreen(library: Library, sport: Sport, old: String?, onBack: () -> Unit) {
    val settings by library.settings.data.collectAsState()
    val before = remember(old) { old?.let(::workoutOf) }
    var name by rememberSaveable { mutableStateOf(before?.title.orEmpty()) }
    // What the numbers can't say is shown as text, which can say everything.
    val known = remember(before) { before?.let { Intervals.of(it.blocks) } }
    var way by rememberSaveable {
        mutableIntStateOf(if (before == null || known != null) 1 else 2)
    }
    var text by rememberSaveable {
        mutableStateOf(before?.let { writeSteps(it.blocks) }.orEmpty())
    }
    var intervals by rememberSaveable {
        mutableStateOf(known ?: Intervals(aim = if (sport.onFoot) Aim.PACE else Aim.ZONE))
    }
    val blocks =
        when (way) {
            0 -> listOf(Block(1, listOf(Step(StepKind.WORK, target = intervals.target))))
            1 -> intervals.blocks()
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
                IntervalSteppers(intervals) { intervals = it }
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
                AimParts(intervals) { intervals = it }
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
