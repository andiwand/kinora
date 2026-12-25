package at.stefl.kinora.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Expected
import at.stefl.kinora.core.FoodGoal
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.axis
import at.stefl.kinora.core.energyOf
import at.stefl.kinora.core.foodGoal
import at.stefl.kinora.shared.FoodRow
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Icons
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.SettingsData
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** An estimate isn't known to the kilocalorie, and shouldn't look as if it were. */
fun about(kcal: Double): String = Format.count((kcal / 10).roundToInt() * 10)

@Composable
fun rememberExpected(library: Library, day: DayResult?): Expected? {
    val expected by produceState<Expected?>(null, day) { value = day?.let { library.expected(it) } }
    return expected
}

/** The profile with the last weight from a scale or Health Connect, when none was typed in. */
@Composable
fun rememberProfile(library: Library, settings: SettingsData): Profile {
    val profile by produceState(settings.profile, settings.profile) { value = library.profile() }
    return profile
}

/** What to eat today, or null while height, weight and age aren't known. */
fun goalOf(
    settings: SettingsData,
    profile: Profile,
    day: DayResult?,
    expected: Expected?,
): FoodGoal? {
    val rest = profile.restingEnergy(LocalDate.now().year) ?: return null
    // Without enough days before, only what is certain.
    val burned = expected?.likely ?: ((day?.activeEnergy ?: 0.0) + rest)
    return foodGoal(burned, settings.foodDifference, rest, profile.weightKg ?: return null)
}

/** Today's energy: used so far, and where the day will probably end. */
@Composable
fun EnergyScreen(library: Library, open: (Route) -> Unit, onBack: () -> Unit) {
    val today = today()
    val day by remember(today) { library.watchDay(today) }.collectAsState(null)
    val expected = rememberExpected(library, day)
    Page(stringResource(R.string.burned), onBack) {
        val now = day
        val soFar = now?.energy ?: return@Page
        Column(Modifier.padding(horizontal = 12.dp)) {
            Quiet(
                stringResource(if (expected == null) R.string.so_far else R.string.probably_tonight)
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(about(expected?.likely ?: soFar), style = Type.hero)
                Quiet(
                    stringResource(R.string.kcal),
                    Modifier.padding(start = 8.dp, bottom = 14.dp),
                )
            }
            Quiet(
                if (expected == null) stringResource(R.string.expected_later)
                else
                    stringResource(
                        R.string.expected_range,
                        about(expected.low),
                        about(expected.high),
                    )
            )
        }
        Card(Modifier.fillMaxWidth()) {
            DayEnergy(now, soFar, expected)
        }
        val active = now.activeEnergy ?: 0.0
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Fact(Format.orNone(soFar - active), stringResource(R.string.at_rest))
                Fact(Format.orNone(active), stringResource(R.string.by_moving))
                expected?.let {
                    Fact(about(it.toCome.sum()), stringResource(R.string.moving_to_come))
                }
            }
        }
        Pill(stringResource(R.string.days_before), Modifier.fillMaxWidth()) {
            open(Route.Follow(Trend.ENERGY))
        }
        Card(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.how_worked_out))
            Quiet(stringResource(R.string.what_expected), Modifier.padding(top = 6.dp))
        }
    }
}

/** The day adding up: a full line for what was used, a pale one for what probably comes. */
@Composable
private fun DayEnergy(day: DayResult, soFar: Double, expected: Expected?) {
    val time = LocalTime.now().let { it.hour + it.minute / 60.0 }
    val rest = (soFar - (day.activeEnergy ?: 0.0)) / time.coerceAtLeast(0.1)
    val hour = time.toInt()
    var sum = 0.0
    val used =
        (0..hour).map { h ->
            val before = h.toDouble() to sum + rest * h
            sum += day.activeByHour[h].coerceAtLeast(0.0)
            before
        } + (time to soFar)
    val coming =
        if (expected == null) emptyList()
        else {
            var more = soFar
            listOf(time to soFar) +
                expected.toCome.mapIndexed { i, active ->
                    val end = hour + i + 1.0
                    more += active + rest * (end - maxOf(time, hour + i.toDouble()))
                    end to more
                }
        }
    val top = maxOf(soFar, expected?.likely ?: 0.0) * 1.05
    var marker by remember { mutableStateOf<Int?>(null) }
    val all = used + coming.drop(1)
    val at = marker?.let { all.getOrNull(it) }
    if (at == null)
        CardTitle(
            stringResource(R.string.today),
            stringResource(R.string.kcal_so_far, Format.orNone(soFar)),
        )
    else {
        val minutes = (at.first * 60).roundToInt()
        // What is still to come is only expected.
        val value = if (at.first > time) about(at.second) else Format.orNone(at.second)
        CardTitle(
            "$value ${stringResource(R.string.kcal)}",
            "${minutes / 60}:${"%02d".format(minutes % 60)}",
        )
    }
    Chart(
        listOfNotNull(
            Series(all.mapIndexed { i, (x, v) -> x to v.takeIf { i < used.size } }, palette.sun),
            Series(
                    all.mapIndexed { i, (x, v) -> x to v.takeIf { i >= used.lastIndex } },
                    palette.quiet.copy(alpha = 0.55f),
                )
                .takeIf { coming.isNotEmpty() },
        ),
        Axis(0.0, top, axis(0.0, top)) { Format.count(it.roundToInt()) },
        listOf(0, 6, 12, 18, 24).map { it.toDouble() to "$it:00" },
        stringResource(
            R.string.chart_from_to,
            stringResource(R.string.burned),
            Format.orNone(soFar),
            Format.orNone(expected?.likely),
        ),
        Modifier.padding(top = 10.dp),
        height = 210.dp,
        from = 0.0,
        to = 24.0,
        area = true,
        marker = marker,
    ) {
        marker = it
    }
    if (expected != null)
        Quiet(stringResource(R.string.grey_expected), Modifier.padding(top = 8.dp))
}

@Composable
fun FoodCard(library: Library, day: DayResult?, settings: SettingsData, onClick: () -> Unit) {
    val today = today().toEpochDay()
    val rows by
        remember(today) { library.store.watchFood(today, today) }.collectAsState(emptyList())
    val goal =
        goalOf(settings, rememberProfile(library, settings), day, rememberExpected(library, day))
    Card(Modifier.fillMaxWidth(), onClick) {
        val eaten = rows.sumOf { it.kcal }
        CardTitle(
            stringResource(R.string.food),
            goal?.let { stringResource(R.string.of_about_kcal, about(it.kcal)) }.orEmpty(),
        )
        if (rows.isEmpty()) Quiet(stringResource(R.string.food_none), Modifier.padding(top = 4.dp))
        else {
            Number(Format.orNone(eaten), stringResource(R.string.kcal))
            goal?.let {
                Progress(
                    (eaten / it.kcal).toFloat(),
                    palette.moss,
                    palette.pale,
                    Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun Nutrient(name: String, eaten: Double?, goal: Double?, color: Color) {
    Column(Modifier.padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(name)
            Quiet(
                when {
                    eaten == null -> Format.NONE
                    goal == null -> stringResource(R.string.grams, eaten.roundToInt())
                    else -> stringResource(R.string.grams_of, eaten.roundToInt(), goal.roundToInt())
                }
            )
        }
        Progress(
            ((eaten ?: 0.0) / (goal ?: 1.0)).toFloat(),
            color,
            palette.pale,
            Modifier.padding(top = 6.dp),
        )
    }
}

/** What was eaten on a day, beside what the day needs. */
@Composable
fun FoodScreen(library: Library, open: (Route) -> Unit, onBack: () -> Unit) {
    val today = today()
    var back by rememberSaveable { mutableLongStateOf(0) }
    val date = today.minusDays(back)
    val number = date.toEpochDay()
    val settings by library.settings.data.collectAsState()
    val rows by
        remember(number) { library.store.watchFood(number, number) }.collectAsState(emptyList())
    val day by remember(date) { library.watchDay(date) }.collectAsState(null)
    val expected = if (back == 0L) rememberExpected(library, day) else null
    val profile = rememberProfile(library, settings)
    // Of a day that is over we know what it used.
    val goal =
        if (back == 0L) goalOf(settings, profile, day, expected)
        else
            profile.restingEnergy(date.year)?.let { rest ->
                foodGoal(
                    day?.energy ?: rest,
                    settings.foodDifference,
                    rest,
                    profile.weightKg ?: return@let null,
                )
            }
    Page(stringResource(R.string.food), onBack) {
        DaySwitch(today, back) { back = it }
        val eaten = rows.sumOf { it.kcal }
        fun sum(value: (FoodRow) -> Double?) =
            rows.mapNotNull(value).takeIf { it.isNotEmpty() }?.sum()
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                Number(Format.orNone(eaten), stringResource(R.string.kcal_eaten))
                goal?.let {
                    val left = it.kcal - eaten
                    Quiet(
                        stringResource(
                            if (left >= 0) R.string.kcal_left else R.string.kcal_over,
                            about(abs(left)),
                        ),
                        Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            goal?.let {
                Progress(
                    (eaten / it.kcal).toFloat(),
                    palette.moss,
                    palette.pale,
                    Modifier.padding(top = 10.dp),
                )
                Quiet(
                    stringResource(R.string.goal_about, about(it.kcal)),
                    Modifier.padding(top = 6.dp),
                )
            }
            if (goal == null)
                Quiet(stringResource(R.string.needs_profile), Modifier.padding(top = 6.dp))
            Nutrient(
                stringResource(R.string.protein),
                sum { it.protein },
                goal?.protein,
                palette.lake,
            )
            Nutrient(stringResource(R.string.carbs), sum { it.carbs }, goal?.carbs, palette.sun)
            Nutrient(stringResource(R.string.fat), sum { it.fat }, goal?.fat, palette.dusk)
            val unknown = rows.count { it.protein == null || it.carbs == null || it.fat == null }
            if (unknown > 0)
                Quiet(
                    stringResource(R.string.nutrients_missing, unknown),
                    Modifier.padding(top = 10.dp),
                )
        }
        Pill(stringResource(R.string.food_add), Modifier.fillMaxWidth(), strong = true) {
            open(Route.Eat(number, null))
        }
        if (rows.isNotEmpty())
            Card(Modifier.fillMaxWidth()) {
                for (row in rows) Row(
                    Modifier.fillMaxWidth()
                        .clickable { open(Route.Eat(number, row.id)) }
                        .padding(vertical = 10.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Text(row.name, Modifier.weight(1f).padding(end = 12.dp))
                    Quiet(stringResource(R.string.kcal_value, Format.orNone(row.kcal)))
                }
            }
        Card(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.food_goal))
            Stepper(
                stringResource(R.string.food_difference),
                settings.foodDifference,
                50,
                -500..500,
                text =
                    settings.foodDifference.let { if (it > 0) "+$it" else "$it".replace('-', '−') },
            ) { v ->
                library.settings.change { it.copy(foodDifference = v) }
            }
            Quiet(stringResource(R.string.food_goal_hint), Modifier.padding(top = 6.dp))
        }
        Pill(stringResource(R.string.days_before), Modifier.fillMaxWidth()) {
            open(Route.Follow(Trend.EATEN))
        }
    }
}

/** Something new to write down, or an entry to change. */
@Composable
fun EatScreen(library: Library, day: Long, id: String?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val known by produceState(emptyList<FoodRow>()) { value = library.store.knownFood() }
    var old by remember { mutableStateOf<FoodRow?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var portions by rememberSaveable { mutableDoubleStateOf(1.0) }
    fun fill(row: FoodRow) {
        name = row.name
        kcal = plain(row.kcal)
        protein = row.protein?.let(::plain).orEmpty()
        carbs = row.carbs?.let(::plain).orEmpty()
        fat = row.fat?.let(::plain).orEmpty()
    }
    LaunchedEffect(id) {
        val row = id?.let { library.store.food(it) } ?: return@LaunchedEffect
        // Typed text survives a turn of the screen.
        if (name.isEmpty()) fill(row)
        old = row
    }
    // A second tap must not write it down twice.
    var saving by remember { mutableStateOf(false) }
    val p = numberOf(protein, GRAMS)
    val c = numberOf(carbs, GRAMS)
    val f = numberOf(fat, GRAMS)
    val added =
        if (p == null && c == null && f == null) null else energyOf(p ?: 0.0, c ?: 0.0, f ?: 0.0)
    val energy = numberOf(kcal, KCAL) ?: added.takeIf { kcal.isBlank() }
    val valid =
        name.isNotBlank() &&
            energy != null &&
            listOf(protein, carbs, fat).all { it.isBlank() || numberOf(it, GRAMS) != null }
    Page(stringResource(if (id == null) R.string.food_add else R.string.food_change), onBack) {
        Card(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                name,
                { name = it.take(80) },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.food_name)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            val fitting =
                if (id != null) emptyList()
                else known.filter { it.name.contains(name.trim(), true) && it.name != name }.take(6)
            if (fitting.isNotEmpty())
                FlowRow(
                    Modifier.padding(top = 10.dp),
                    Arrangement.spacedBy(8.dp),
                    Arrangement.spacedBy(8.dp),
                ) {
                    for (row in fitting) Pill(row.name) { fill(row) }
                }
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
                NumberField(
                    stringResource(R.string.kcal),
                    kcal,
                    KCAL,
                    Modifier.weight(1f),
                ) {
                    kcal = it
                }
                NumberField(
                    stringResource(R.string.protein_g),
                    protein,
                    GRAMS,
                    Modifier.weight(1f),
                ) {
                    protein = it
                }
            }
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
                NumberField(stringResource(R.string.carbs_g), carbs, GRAMS, Modifier.weight(1f)) {
                    carbs = it
                }
                NumberField(stringResource(R.string.fat_g), fat, GRAMS, Modifier.weight(1f)) {
                    fat = it
                }
            }
            if (kcal.isBlank() && added != null)
                Quiet(
                    stringResource(R.string.kcal_from_grams, Format.orNone(added)),
                    Modifier.padding(top = 8.dp),
                )
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.portions), Modifier.weight(1f))
                TextButton({ portions = (portions - 0.5).coerceAtLeast(0.5) }) {
                    Text("−", style = Type.sentence)
                }
                Text(plain(portions), style = Type.title)
                TextButton({ portions = (portions + 0.5).coerceAtMost(20.0) }) {
                    Text("+", style = Type.sentence)
                }
            }
        }
        Pill(
            if (energy == null) stringResource(R.string.save)
            else stringResource(R.string.save_kcal, Format.orNone(energy * portions)),
            Modifier.fillMaxWidth(),
            strong = valid,
        ) {
            if (!valid || saving) return@Pill
            saving = true
            scope.launch {
                library.store.putFood(
                    FoodRow(
                        old?.id ?: UUID.randomUUID().toString(),
                        old?.day ?: day,
                        old?.time ?: System.currentTimeMillis(),
                        name.trim(),
                        energy!! * portions,
                        p?.times(portions),
                        c?.times(portions),
                        f?.times(portions),
                    )
                )
                onBack()
            }
        }
        if (id != null)
            Pill(stringResource(R.string.remove), Modifier.fillMaxWidth()) {
                scope.launch {
                    library.store.removeFood(id)
                    onBack()
                }
            }
    }
}

private val GRAMS = 0.0..2000.0
private val KCAL = 0.0..20_000.0

/** One day back or forth, never beyond today. */
@Composable
fun DaySwitch(today: LocalDate, back: Long, change: (Long) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton(Icons.Back, stringResource(R.string.day_before)) { change(back + 1) }
        Text(
            if (back == 0L) stringResource(R.string.today)
            else today.minusDays(back).format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
            style = Type.title,
        )
        IconButton(
            Icons.Next,
            stringResource(R.string.day_after),
            if (back > 0) palette.text else palette.quiet.copy(alpha = 0.3f),
        ) {
            if (back > 0) change(back - 1)
        }
    }
