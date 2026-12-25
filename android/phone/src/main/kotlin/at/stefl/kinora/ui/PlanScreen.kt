package at.stefl.kinora.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Focus
import at.stefl.kinora.core.Plan
import at.stefl.kinora.core.PlanError
import at.stefl.kinora.core.PlanWish
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.doneOf
import at.stefl.kinora.core.makePlan
import at.stefl.kinora.core.readPlan
import at.stefl.kinora.core.writePlan
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.PlanRow
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.leftOver
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.summary
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Speed to guess the length of steps that are given in minutes, for sums only. */
private const val EASY = 2.7

private fun kilometres(plan: Plan, week: Int) =
    plan.weeks[week]
        .days
        .filter { it.workout.sport == Sport.RUN }
        .sumOf { it.workout.metres(EASY) } / 1000

/** The workouts of a week as days and sports, as [doneOf] wants them. */
fun madeIn(monday: LocalDate, workouts: List<WorkoutRow>): List<Pair<DayOfWeek, Sport>> =
    workouts
        .map { dateOf(it.startedAt) to Sport.valueOf(it.sport) }
        .filter { it.first >= monday && it.first < monday.plusDays(7) }
        .map { it.first.dayOfWeek to it.second }

private fun doneIn(plan: Plan, week: Int, monday: LocalDate, workouts: List<WorkoutRow>) =
    doneOf(plan.weeks[week].days.map { it.day to it.workout.sport }, madeIn(monday, workouts))

/** The plan that is followed, week by week, and the ways to get one. */
@Composable
fun PlanScreen(library: Library, open: (Route) -> Unit, onBack: () -> Unit) {
    val rows by remember { library.store.watchPlans() }.collectAsState(null)
    val workouts by remember { library.store.watchWorkouts() }.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    val all = rows ?: return
    val row = all.firstOrNull { it.active }
    val plan = remember(row) { row?.let { readPlan(it.text).plan } }
    Page(stringResource(R.string.plan), onBack) {
        if (row != null && plan != null)
            // Another plan begins at its own week.
            key(row.id, row.start) { Followed(library, row, plan, workouts, open) }
        else
            Card(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.no_plan), style = Type.title)
                Quiet(stringResource(R.string.no_plan_hint), Modifier.padding(top = 4.dp))
            }
        val new = row == null
        Pill(stringResource(R.string.make_plan), Modifier.fillMaxWidth(), strong = new) {
            open(Route.MakePlan)
        }
        Pill(stringResource(R.string.take_plan), Modifier.fillMaxWidth()) {
            open(Route.PlanText(null, ""))
        }
        val others = all.filter { it != row }
        if (others.isNotEmpty())
            Card(Modifier.fillMaxWidth()) {
                CardTitle(stringResource(R.string.other_plans))
                for (other in others) Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(titleOf(other), Modifier.weight(1f))
                    TextButton({ open(Route.PlanText(other.id, "")) }) {
                        Text(stringResource(R.string.look))
                    }
                    TextButton({ scope.launch { library.removePlan(other.id) } }) {
                        Text(stringResource(R.string.remove))
                    }
                }
            }
    }
}

private fun titleOf(row: PlanRow) =
    row.text.lineSequence().firstOrNull { it.startsWith("# ") }?.drop(2)?.trim().orEmpty()

@Composable
private fun Followed(
    library: Library,
    row: PlanRow,
    plan: Plan,
    workouts: List<WorkoutRow>,
    open: (Route) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val today = today()
    val first = LocalDate.ofEpochDay(row.start)
    val current = Math.floorDiv(today.toEpochDay() - row.start, 7L).toInt()
    var picked by rememberSaveable { mutableIntStateOf(current) }
    // The plan may have become shorter since.
    val week = picked.coerceIn(plan.weeks.indices)
    var stopping by rememberSaveable { mutableStateOf(false) }
    val shown = plan.weeks[week]
    val monday = first.plusDays(week * 7L)
    val done = doneIn(plan, week, monday, workouts)
    val format = DateTimeFormatter.ofPattern("d MMM")

    Card(Modifier.fillMaxWidth()) {
        Text(plan.title, style = Type.title)
        if (plan.notes.isNotEmpty()) Quiet(plan.notes, Modifier.padding(top = 4.dp))
        if (current < 0)
            Quiet(
                stringResource(R.string.plan_begins, first.format(format)),
                Modifier.padding(top = 8.dp),
            )
        if (current > plan.weeks.lastIndex)
            Quiet(stringResource(R.string.plan_over), Modifier.padding(top = 8.dp))
        WeekBars(plan, week, current) { picked = it }
    }
    Card(Modifier.fillMaxWidth()) {
        CardTitle(
            stringResource(R.string.week_number, week + 1, plan.weeks.size),
            stringResource(
                R.string.range,
                monday.format(format),
                monday.plusDays(6).format(format),
            ),
        )
        val sum = kilometres(plan, week)
        Quiet(
            listOf(
                    shown.title,
                    if (sum >= 1) stringResource(R.string.about_km, "${sum.roundToInt()}") else "",
                    stringResource(R.string.done_of, done.size, shown.days.size),
                )
                .filter { it.isNotEmpty() }
                .joinToString(", ")
        )
        shown.days.forEachIndexed { i, day ->
            val date = monday.plusDays(day.day.value - 1L)
            DayLine(
                day.day.getDisplayName(TextStyle.SHORT, locale),
                day.workout.title,
                resources.summary(day.workout),
                i in done,
                date == today,
            )
        }
        if (week == current)
            Pill(
                stringResource(R.string.to_start),
                Modifier.fillMaxWidth().padding(top = 12.dp),
                strong = true,
            ) {
                open(Route.Main(Tab.START))
            }
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Pill(stringResource(R.string.change), Modifier.weight(1f)) {
                open(Route.PlanText(row.id, ""))
            }
            Pill(stringResource(R.string.share), Modifier.weight(1f)) {
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, plan.title)
                            .putExtra(Intent.EXTRA_TEXT, row.text),
                        null,
                    )
                )
            }
        }
        TextButton({ stopping = true }, Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.stop_plan))
        }
    }
    if (stopping)
        AlertDialog(
            { stopping = false },
            {
                TextButton({
                    stopping = false
                    scope.launch { library.putPlan(row.copy(active = false)) }
                }) {
                    Text(stringResource(R.string.stop_plan))
                }
            },
            dismissButton = {
                TextButton({ stopping = false }) { Text(stringResource(R.string.cancel)) }
            },
            title = { Text(stringResource(R.string.stop_plan)) },
            text = { Text(stringResource(R.string.stop_plan_hint)) },
        )
}

/** All weeks as bars of their kilometres. A tap shows a week. */
@Composable
private fun WeekBars(plan: Plan, selected: Int, current: Int, select: (Int) -> Unit) {
    val sums = plan.weeks.indices.map { kilometres(plan, it) }
    val top = sums.max().coerceAtLeast(1.0)
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp).height(84.dp),
        Arrangement.spacedBy(if (sums.size > 16) 2.dp else 5.dp),
        Alignment.Bottom,
    ) {
        sums.forEachIndexed { i, km ->
            val label = stringResource(R.string.week_number, i + 1, sums.size)
            Box(
                Modifier.weight(1f)
                    .height(84.dp)
                    .selectable(i == selected, role = Role.Tab) { select(i) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(
                    Modifier.widthIn(max = 26.dp)
                        .fillMaxWidth()
                        .height((84 * km / top).dp.coerceAtLeast(8.dp))
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            if (i == selected) palette.lake
                            else if (i < current) palette.shallow else palette.pale
                        )
                )
            }
        }
    }
}

@Composable
private fun DayLine(day: String, title: String, text: String, done: Boolean, today: Boolean) {
    val state = stringResource(if (done) R.string.is_done else R.string.is_open)
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            day,
            Modifier.width(48.dp),
            style = Type.label,
            color = if (today) palette.lake else palette.quiet,
        )
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title)
            if (text.isNotEmpty()) Quiet(text)
        }
        Box(
            Modifier.padding(top = 4.dp)
                .size(14.dp)
                .clip(CircleShape)
                .background(if (done) palette.moss else palette.pale)
                .semantics { contentDescription = state }
        )
    }
}

/** What the plan has for today, on the first page. */
@Composable
fun TodayPlan(library: Library, workouts: List<WorkoutRow>, onClick: () -> Unit) {
    val settings by library.settings.data.collectAsState()
    val today = today()
    val left =
        remember(settings.agenda, today, workouts) {
            settings.leftOver(today, madeIn(mondayOf(today), workouts))
        }
    val resources = LocalResources.current
    for ((_, workout) in left.filter { it.first == today }) Card(
        Modifier.fillMaxWidth(),
        onClick,
    ) {
        CardTitle(workout.title, stringResource(R.string.plan_today))
        val text = resources.summary(workout)
        if (text.isNotEmpty()) Quiet(text, Modifier.padding(top = 4.dp))
    }
}

/** The plan on the training page, or the way to one. */
@Composable
fun PlanCard(library: Library, workouts: List<WorkoutRow>, onClick: () -> Unit) {
    val rows by remember { library.store.watchPlans() }.collectAsState(null)
    val row = (rows ?: return).firstOrNull { it.active }
    val plan = remember(row) { row?.let { readPlan(it.text).plan } }
    Card(Modifier.fillMaxWidth(), onClick) {
        if (row == null || plan == null) {
            CardTitle(stringResource(R.string.plan))
            Quiet(stringResource(R.string.no_plan_hint), Modifier.padding(top = 4.dp))
            return@Card
        }
        val today = LocalDate.now()
        val week = Math.floorDiv(today.toEpochDay() - row.start, 7L).toInt()
        CardTitle(
            plan.title,
            if (week in plan.weeks.indices)
                stringResource(R.string.week_number, week + 1, plan.weeks.size)
            else "",
        )
        if (week !in plan.weeks.indices) {
            val first = LocalDate.ofEpochDay(row.start)
            Quiet(
                if (week < 0)
                    stringResource(
                        R.string.plan_begins,
                        first.format(DateTimeFormatter.ofPattern("d MMM")),
                    )
                else stringResource(R.string.plan_over)
            )
            return@Card
        }
        val done = doneIn(plan, week, mondayOf(today), workouts)
        val days = plan.weeks[week].days
        Quiet(stringResource(R.string.done_of, done.size, days.size))
        val next =
            days.filterIndexed { i, day -> i !in done && day.day >= today.dayOfWeek }.firstOrNull()
        if (next != null)
            DayLine(
                next.day.getDisplayName(TextStyle.SHORT, locale),
                next.workout.title,
                LocalResources.current.summary(next.workout),
                false,
                next.day == today.dayOfWeek,
            )
    }
}

/** This Monday or the next one. */
@Composable
private fun Begin(next: Boolean, change: (Boolean) -> Unit) =
    Card(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.begin))
        Choices(
            listOf(stringResource(R.string.begin_now), stringResource(R.string.begin_next)),
            if (next) 1 else 0,
            Modifier.padding(top = 10.dp),
        ) {
            change(it == 1)
        }
    }

private fun startOf(next: Boolean) =
    mondayOf(LocalDate.now()).plusDays(if (next) 7 else 0).toEpochDay()

private val GOALS =
    listOf(
        5000.0 to R.string.goal_5k,
        10_000.0 to R.string.goal_10k,
        21_097.5 to R.string.goal_half,
        42_195.0 to R.string.goal_marathon,
    )

/** A few questions, then a plan. It is shown while the answers change. */
@Composable
fun MakePlanScreen(library: Library, onDone: () -> Unit, onBack: () -> Unit) {
    val workouts by remember { library.store.watchWorkouts() }.collectAsState(null)
    val runs = workouts?.filter { it.sport == Sport.RUN.name } ?: return
    val today = today()
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val now =
        remember(runs) {
            val from = today.minusDays(28)
            (runs.filter { dateOf(it.startedAt) > from }.sumOf { it.metres } / 4000).roundToInt()
        }
    val vo2max = remember(runs) { vo2maxLine(runs).lastOrNull()?.second?.value }
    var focus by rememberSaveable { mutableStateOf(Focus.ENDURANCE) }
    var goal by rememberSaveable { mutableIntStateOf(1) }
    var weeks by rememberSaveable { mutableIntStateOf(10) }
    var weekKm by rememberSaveable { mutableIntStateOf(now) }
    var days by rememberSaveable {
        mutableStateOf(listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY))
    }
    var next by rememberSaveable { mutableStateOf(today.dayOfWeek > DayOfWeek.TUESDAY) }
    val goalName = stringResource(GOALS[goal].second)
    val title =
        stringResource(
            if (focus == Focus.PACE) R.string.plan_faster else R.string.plan_longer,
            goalName,
        )
    val plan =
        remember(focus, goal, weeks, weekKm, days, vo2max, title) {
            makePlan(
                title,
                PlanWish(GOALS[goal].first, weeks, days.toSet(), weekKm.toDouble(), vo2max, focus),
            )
        }
    Page(stringResource(R.string.make_plan), onBack) {
        Card(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.plan_what_for))
            Choices(
                listOf(stringResource(R.string.run_longer), stringResource(R.string.run_faster)),
                focus.ordinal,
                Modifier.padding(top = 10.dp),
            ) {
                focus = Focus.entries[it]
            }
            FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp)) {
                GOALS.forEachIndexed { i, (_, name) ->
                    FilterChip(goal == i, { goal = i }, { Text(stringResource(name)) })
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.plan_days))
            FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(8.dp)) {
                for (day in DayOfWeek.entries) FilterChip(
                    day in days,
                    {
                        val changed = if (day in days) days - day else days + day
                        if (changed.isNotEmpty()) days = changed
                    },
                    { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                )
            }
            Stepper(stringResource(R.string.plan_weeks), weeks, 1, 4..30) { weeks = it }
            Stepper(stringResource(R.string.plan_now), weekKm, 1, 0..150) { weekKm = it }
            Quiet(
                if (vo2max == null) stringResource(R.string.plan_by_zones)
                else stringResource(R.string.plan_by_pace, Format.decimal(vo2max, 0)),
                Modifier.padding(top = 8.dp),
            )
        }
        Begin(next) { next = it }
        Card(Modifier.fillMaxWidth()) {
            var week by remember { mutableIntStateOf(0) }
            val at = week.coerceIn(plan.weeks.indices)
            Text(plan.title, style = Type.title)
            WeekBars(plan, at, -1) { week = it }
            Quiet(
                stringResource(R.string.week_number, at + 1, plan.weeks.size) +
                    ", " +
                    stringResource(R.string.about_km, "${kilometres(plan, at).roundToInt()}"),
                Modifier.padding(top = 8.dp),
            )
            val resources = LocalResources.current
            for (day in plan.weeks[at].days) DayLine(
                day.day.getDisplayName(TextStyle.SHORT, locale),
                day.workout.title,
                resources.summary(day.workout),
                done = false,
                today = false,
            )
        }
        if (GOALS[goal].first / 1000 > (weekKm + weeks * 1.5) * 1.1)
            Card(Modifier.fillMaxWidth()) { Quiet(stringResource(R.string.plan_short)) }
        Quiet(stringResource(R.string.plan_advice), Modifier.padding(horizontal = 12.dp))
        Pill(stringResource(R.string.follow_plan), Modifier.fillMaxWidth(), strong = true) {
            if (saving) return@Pill
            saving = true
            scope.launch {
                library.putPlan(
                    PlanRow("${UUID.randomUUID()}", writePlan(plan), startOf(next), true)
                )
                onDone()
            }
        }
    }
}

/** A plan as text: pasted, from a file, shared by another app, or the one that is there. */
@Composable
fun PlanTextScreen(
    library: Library,
    id: String?,
    shared: String,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var saving by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(shared) }
    var old by remember { mutableStateOf<PlanRow?>(null) }
    var loaded by rememberSaveable { mutableStateOf(false) }
    var next by rememberSaveable {
        mutableStateOf(LocalDate.now().dayOfWeek > DayOfWeek.TUESDAY)
    }
    var unread by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        old = library.store.plans().firstOrNull { it.id == id }
        if (!loaded) old?.let { text = it.text }
        loaded = true
    }
    val opening =
        rememberLauncherForActivityResult(OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val read =
                    withContext(Dispatchers.IO) {
                        try {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                input.reader().buffered().let { reader ->
                                    val some = CharArray(MOST_TEXT)
                                    var size = 0
                                    // A file from the cloud comes in pieces.
                                    while (size < some.size) {
                                        val more = reader.read(some, size, some.size - size)
                                        if (more < 0) break
                                        size += more
                                    }
                                    String(some, 0, size)
                                }
                            }
                        } catch (_: IOException) {
                            null
                        }
                    }
                unread = read == null
                if (read != null) text = read
            }
        }
    val read = remember(text) { readPlan(text) }
    val plan = read.plan
    val followed = old?.active == true
    Page(stringResource(if (id == null) R.string.take_plan else R.string.plan), onBack) {
        if (id == null)
            Card(Modifier.fillMaxWidth()) {
                CardTitle(stringResource(R.string.ask_model))
                Quiet(stringResource(R.string.ask_model_hint), Modifier.padding(top = 4.dp))
                val prompt = stringResource(R.string.prompt)
                val label = stringResource(R.string.plan)
                Pill(
                    stringResource(R.string.copy_prompt),
                    Modifier.padding(top = 12.dp).fillMaxWidth(),
                ) {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, prompt)))
                    }
                }
            }
        Card(Modifier.fillMaxWidth()) {
            if (id == null)
                Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                    Pill(stringResource(R.string.paste), Modifier.weight(1f)) {
                        scope.launch {
                            clipboard
                                .getClipEntry()
                                ?.clipData
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.let { text = it.toString().take(MOST_TEXT) }
                        }
                    }
                    Pill(stringResource(R.string.open_file), Modifier.weight(1f)) {
                        opening.launch(arrayOf("text/*", "application/octet-stream"))
                    }
                }
            OutlinedTextField(
                text,
                { text = it.take(MOST_TEXT) },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.plan_text)) },
                isError = text.isNotBlank() && plan == null,
                minLines = 6,
                maxLines = 16,
            )
            if (unread) Quiet(stringResource(R.string.file_unread), Modifier.padding(top = 8.dp))
            if (text.isNotBlank())
                for (error in read.errors.take(6)) Text(
                    stringResource(wrong(error.what), error.line, error.text.take(60)),
                    Modifier.padding(top = 8.dp),
                    style = Type.label,
                    color = palette.heart,
                )
            if (plan != null)
                Quiet(
                    stringResource(
                        R.string.plan_read,
                        plan.title,
                        plan.weeks.size,
                        plan.weeks.sumOf { it.days.size },
                    ),
                    Modifier.padding(top = 8.dp),
                )
        }
        if (!followed) Begin(next) { next = it }
        if (plan != null)
            Pill(
                stringResource(if (followed) R.string.save else R.string.follow_plan),
                Modifier.fillMaxWidth(),
                strong = true,
            ) {
                if (saving) return@Pill
                saving = true
                scope.launch {
                    library.putPlan(
                        PlanRow(
                            id ?: "${UUID.randomUUID()}",
                            writePlan(plan),
                            old?.takeIf { followed }?.start ?: startOf(next),
                            true,
                        )
                    )
                    onDone()
                }
            }
    }
}

private const val MOST_TEXT = 60_000

private fun wrong(what: PlanError.What) =
    when (what) {
        PlanError.What.DAY -> R.string.wrong_day
        PlanError.What.WEEK -> R.string.wrong_week
        PlanError.What.STEP -> R.string.wrong_step
        PlanError.What.AMOUNT -> R.string.wrong_amount
        PlanError.What.TARGET -> R.string.wrong_target
        PlanError.What.REPEAT -> R.string.wrong_repeat
        PlanError.What.EMPTY -> R.string.wrong_empty
    }
