package at.stefl.kinora.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.Detail
import at.stefl.kinora.Files
import at.stefl.kinora.Form
import at.stefl.kinora.Ground
import at.stefl.kinora.R
import at.stefl.kinora.Telling
import at.stefl.kinora.core.Daylight
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.core.daylight
import at.stefl.kinora.core.kindOf
import at.stefl.kinora.core.moonAt
import at.stefl.kinora.shared.Around
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Shore
import at.stefl.kinora.shared.SurroundingsRow
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.palette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A workout as a picture or as words. One chooses what they say, and sees it before it leaves. */
@Composable
fun ShareScreen(library: Library, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val row by remember(id) { library.store.watchWorkout(id) }.collectKept(null)
    val result by produceKept<WorkoutResult?>(null, id) { value = library.result(id) }
    val around by
        produceKept<SurroundingsRow?>(null, row) { value = row?.let { library.surroundings(it) } }
    // By name, so that they are still there after the phone was turned.
    var chosen by rememberSaveable {
        mutableStateOf(Detail.entries.filter { it.usual }.joinToString(",") { it.name })
    }
    var form by rememberSaveable { mutableStateOf(Form.UPRIGHT) }
    var ground by rememberSaveable { mutableStateOf(Ground.LAKE) }

    val workout = row
    val calculated = result
    if (workout == null || calculated == null)
        return Box(Modifier.fillMaxSize().background(palette.background))
    val start = Instant.ofEpochMilli(workout.startedAt).atZone(ZoneId.systemDefault())
    val title = titleOf(workout)
    val date =
        start.format(
            DateTimeFormatter.ofPattern(patternOf("EEEE d MMMM", start.toLocalDate()), locale)
        )
    val place =
        listOfNotNull(
                around?.place,
                around?.celsius?.let { stringResource(R.string.degrees, it.roundToInt()) },
                around?.code?.let(::kindOf)?.let { skyName(it).lowercase() },
            )
            .joinToString(", ")
    val telling =
        remember(resources, workout, calculated, title, date, place) {
            Telling(resources, workout, calculated, title, date, place)
        }
    val details =
        remember(chosen) { Detail.entries.filter { it.name in chosen.split(",") }.toSet() }
    val shore = remember(workout, calculated) { shoreOf(Around.of(context), workout, calculated) }
    val picture by
        produceState<Telling.Picture?>(null, telling, details, form, ground) {
            value =
                withContext(Dispatchers.Default) {
                    telling.picture(context, details, form, ground, shore)
                }
        }

    Page(stringResource(R.string.share), onBack) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            val shown = picture
            val shape = RoundedCornerShape(24.dp)
            if (shown == null)
                Box(Modifier.heightIn(max = PREVIEW.dp).aspectRatio(1080f / form.height))
            else
                Image(
                    remember(shown) { shown.bitmap.asImageBitmap() },
                    telling.text(details),
                    Modifier.heightIn(max = PREVIEW.dp)
                        .aspectRatio(shown.bitmap.width / shown.bitmap.height.toFloat())
                        .clip(shape),
                )
        }
        if (picture?.crowded == true) Quiet(stringResource(R.string.share_crowded))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Pill(stringResource(R.string.share_picture), Modifier.weight(1f), strong = true) {
                val ready = picture ?: return@Pill
                scope.launch {
                    context.startActivity(Files.sharePicture(context, workout, ready.bitmap))
                }
            }
            Pill(stringResource(R.string.share_text), Modifier.weight(1f)) {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, telling.text(details)),
                        null,
                    )
                )
            }
        }
        Choices(Form.entries.map { stringResource(it.title) }, form.ordinal) {
            form = Form.entries[it]
        }
        Choices(Ground.entries.map { stringResource(it.title) }, ground.ordinal) {
            ground = Ground.entries[it]
        }
        Card(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.share_details))
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                for (detail in telling.known) FilterChip(
                    detail in details,
                    {
                        val next = if (detail in details) details - detail else details + detail
                        chosen = next.joinToString(",") { it.name }
                    },
                    { Text(stringResource(detail.title)) },
                )
            }
            Quiet(stringResource(R.string.share_hint), Modifier.padding(top = 8.dp))
        }
    }
}

/** How high the picture stands on the page. The buttons below it should still be seen. */
private const val PREVIEW = 430

/** The lake as it was in the middle of the workout, with its sun or moon. */
private fun shoreOf(
    around: Around,
    row: WorkoutRow,
    result: WorkoutResult,
): (horizon: Float) -> Shore {
    val zone = ZoneId.systemDefault()
    val middle = Instant.ofEpochMilli(row.startedAt + row.durationMs / 2)
    val time = middle.atZone(zone)
    val spot =
        result.track.firstOrNull()?.let { it.latitude to it.longitude }
            ?: around.place?.let { it.first.toDouble() to it.second.toDouble() }
    val day =
        spot?.let { daylight(time.toLocalDate(), it.first, it.second, zone) } ?: Daylight(6.0, 18.0)
    val moon = spot?.let { moonAt(middle, it.first, it.second, zone) } ?: moonAt(middle)
    val hour = time.hour + time.minute / 60f
    return { horizon -> Shore(hour, day, moon, horizon) }
}
