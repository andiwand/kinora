package at.stefl.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Aim
import at.stefl.kinora.core.Intervals
import at.stefl.kinora.shared.Format

/** Fine steps for short times, coarse ones for long times. */
private fun stepOf(seconds: Int) = if (seconds >= 180) 60 else 15

/** The parts of intervals, to turn up and down. */
@Composable
fun IntervalSteppers(value: Intervals, change: (Intervals) -> Unit) {
    Stepper(stringResource(R.string.warm_up_min), value.warmUpMinutes, 5, 0..60) {
        change(value.copy(warmUpMinutes = it))
    }
    Stepper(stringResource(R.string.repeats), value.times, 1, 1..40) {
        change(value.copy(times = it))
    }
    Choices(
        listOf(stringResource(R.string.by_metres), stringResource(R.string.by_time)),
        if (value.byMetres) 0 else 1,
        Modifier.padding(vertical = 8.dp),
    ) {
        change(value.copy(byMetres = it == 0))
    }
    if (value.byMetres)
        Stepper(
            stringResource(R.string.each_metres),
            value.metres,
            if (value.metres >= 2000) 500 else if (value.metres >= 400) 100 else 50,
            50..20_000,
        ) {
            change(value.copy(metres = it))
        }
    else
        Stepper(
            stringResource(R.string.each_time),
            value.seconds,
            stepOf(value.seconds),
            15..7200,
            Format.clock(value.seconds * 1000L),
        ) {
            change(value.copy(seconds = it))
        }
    Stepper(
        stringResource(R.string.rest_between),
        value.restSeconds,
        stepOf(value.restSeconds),
        0..1200,
        Format.clock(value.restSeconds * 1000L),
    ) {
        change(value.copy(restSeconds = it))
    }
    Stepper(stringResource(R.string.cool_down_min), value.coolDownMinutes, 5, 0..60) {
        change(value.copy(coolDownMinutes = it))
    }
}

/** What to hold on to: a pace, a heart rate zone, or nothing. */
@Composable
fun AimParts(value: Intervals, change: (Intervals) -> Unit) {
    val names =
        listOf(
            Aim.PACE to R.string.pace,
            Aim.ZONE to R.string.aim_zone,
            Aim.NONE to R.string.aim_none,
        )
    Choices(
        names.map { stringResource(it.second) },
        names.indexOfFirst { it.first == value.aim },
        Modifier.padding(top = 10.dp),
    ) {
        change(value.copy(aim = names[it].first))
    }
    if (value.aim == Aim.PACE)
        Stepper(
            stringResource(R.string.aim_pace),
            value.pace,
            5,
            150..900,
            Format.clock(value.pace * 1000L),
        ) {
            change(value.copy(pace = it))
        }
    if (value.aim == Aim.ZONE)
        FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            for (i in 1..5) FilterChip(
                value.zone == i,
                { change(value.copy(zone = i)) },
                { Text("$i") },
            )
        }
}
