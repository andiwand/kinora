package at.stefl.kinora.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import at.stefl.kinora.BuildConfig
import at.stefl.kinora.Files
import at.stefl.kinora.HealthDoor
import at.stefl.kinora.KinoraApp
import at.stefl.kinora.PhoneSteps
import at.stefl.kinora.R
import at.stefl.kinora.core.CellCharge
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Sex
import at.stefl.kinora.core.WirelessShifter
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Nearby
import at.stefl.kinora.shared.SKY_INK
import at.stefl.kinora.shared.ShifterLink
import at.stefl.kinora.shared.ShifterNow
import at.stefl.kinora.shared.Shifters
import at.stefl.kinora.shared.Straps
import at.stefl.kinora.shared.palette
import at.stefl.kinora.shared.summary
import at.stefl.kinora.shared.workoutOf
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(library: Library, open: (Route) -> Unit, onBack: () -> Unit) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by library.settings.data.collectAsState()
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val busy by Files.busy.collectAsState()
    // Goes on when this page is left or turned.
    fun work(block: suspend () -> Unit) {
        (context.applicationContext as KinoraApp).scope.launch(Dispatchers.Main) {
            Files.whileBusy(block)
        }
    }
    val read by Files.importing.collectAsState()
    var restoring by remember { mutableStateOf<Uri?>(null) }
    val door = remember { HealthDoor(context) }
    var asked by remember { mutableIntStateOf(0) }
    val more by produceKept(false, settings.healthConnect, asked) { value = door.couldReadMore() }

    val health =
        rememberLauncherForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) { granted ->
            asked++
            library.settings.change { it.copy(healthConnect = granted.isNotEmpty()) }
            if (granted.isNotEmpty()) scope.launch { door.exchange() }
        }
    val importing =
        rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            work {
                say(
                    Files.import(context, uris).let {
                        when {
                            it.failed == 0 -> resources.getString(R.string.imported, it.read)
                            it.read == 0 -> resources.getString(R.string.import_failed)
                            else -> resources.getString(R.string.imported_some, it.read, it.failed)
                        }
                    }
                )
            }
        }
    val saving =
        rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            work {
                say(
                    try {
                        Files.backup(context, uri)
                        resources.getString(R.string.backup_done)
                    } catch (_: IOException) {
                        resources.getString(R.string.backup_failed)
                    }
                )
            }
        }
    val loading = rememberLauncherForActivityResult(OpenDocument()) { restoring = it }

    Page(stringResource(R.string.settings), onBack) {
        ProfileCard(settings.profile) { profile ->
            library.settings.change { it.copy(profile = profile) }
            // Goes on when this page is left.
            (context.applicationContext as KinoraApp).scope.launch { library.recalculateAll() }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.goals), style = Type.title)
            Stepper(stringResource(R.string.goal_steps), settings.stepGoal, 500, 1000..50_000) { v
                ->
                library.settings.change { it.copy(stepGoal = v) }
            }
            Stepper(stringResource(R.string.goal_moving), settings.movingGoal, 5, 5..300) { v ->
                library.settings.change { it.copy(movingGoal = v) }
            }
            Stepper(stringResource(R.string.goal_floors), settings.floorGoal, 1, 1..100) { v ->
                library.settings.change { it.copy(floorGoal = v) }
            }
            Stepper(stringResource(R.string.goal_week), settings.weekGoalKm, 1, 1..500) { v ->
                library.settings.change { it.copy(weekGoalKm = v) }
            }
            Stepper(
                stringResource(R.string.goal_sleep),
                settings.sleepGoalMinutes,
                15,
                240..720,
                Shape.HOURS,
            ) { v ->
                library.settings.change { it.copy(sleepGoalMinutes = v) }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.cues), style = Type.title)
            Quiet(stringResource(R.string.cues_usual), Modifier.padding(top = 4.dp))
            Toggle(stringResource(R.string.cue_buzz), "", settings.splitBuzz) { on ->
                library.settings.change { it.copy(splitBuzz = on) }
            }
            Toggle(stringResource(R.string.cue_voice), "", settings.splitVoice) { on ->
                library.settings.change { it.copy(splitVoice = on) }
            }
            for (line in settings.workouts) workoutOf(line)?.let { workout ->
                Choice(
                    if (line == settings.usualWorkout)
                        stringResource(R.string.workout_usual, workout.title)
                    else workout.title,
                    resources.summary(workout),
                ) {
                    open(Route.Make(workout.sport, line))
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.devices), style = Type.title)
            Choice(
                settings.strapName ?: stringResource(R.string.strap),
                if (settings.strapAddress == null) stringResource(R.string.strap_connect)
                else stringResource(R.string.connected_change),
            ) {
                open(Route.Strap)
            }
            Choice(
                settings.shifterName ?: stringResource(R.string.shifter),
                if (settings.shifterAddress == null) stringResource(R.string.strap_connect)
                else stringResource(R.string.connected_change),
            ) {
                open(Route.Shifter)
            }
            settings.scaleAddress?.let {
                Choice(settings.scaleName ?: "RENPHO", stringResource(R.string.scale_forget)) {
                    library.settings.change { it.copy(scaleAddress = null, scaleName = null) }
                }
            }
            Quiet(stringResource(R.string.watch_hint), Modifier.padding(top = 10.dp))
        }
        Card(Modifier.fillMaxWidth()) {
            Toggle(
                stringResource(R.string.add_noticed),
                stringResource(R.string.add_noticed_hint),
                settings.addNoticed,
            ) { on ->
                library.settings.change { it.copy(addNoticed = on) }
            }
            Toggle(
                stringResource(R.string.track_food),
                stringResource(R.string.track_food_hint),
                settings.trackFood,
            ) { on ->
                library.settings.change { it.copy(trackFood = on) }
            }
            Toggle(
                stringResource(R.string.online_map),
                if (BuildConfig.GOOGLE_MAPS) stringResource(R.string.map_google)
                else stringResource(R.string.map_open),
                settings.onlineMap,
            ) { on ->
                library.settings.change { it.copy(onlineMap = on) }
            }
            Toggle(
                stringResource(R.string.ask_weather),
                stringResource(R.string.ask_weather_hint),
                settings.askWeather,
            ) { on ->
                library.settings.change { it.copy(askWeather = on) }
            }
            if (door.available)
                Toggle(
                    stringResource(R.string.health_connect),
                    stringResource(R.string.health_connect_hint),
                    settings.healthConnect,
                ) { on ->
                    if (on) health.launch(HealthDoor.PERMISSIONS)
                    else library.settings.change { it.copy(healthConnect = false) }
                }
            if (settings.healthConnect && more)
                Choice(
                    stringResource(R.string.health_more),
                    stringResource(R.string.health_more_hint),
                ) {
                    health.launch(HealthDoor.PERMISSIONS)
                }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.your_data), style = Type.title)
            Quiet(stringResource(R.string.your_data_hint), Modifier.padding(top = 4.dp))
            Choice(
                stringResource(R.string.backup_save),
                stringResource(R.string.backup_save_hint),
            ) {
                if (!busy) saving.launch("kinora-${LocalDate.now()}.zip")
            }
            Choice(
                stringResource(R.string.backup_load),
                stringResource(R.string.backup_load_hint),
            ) {
                if (!busy) loading.launch(arrayOf("application/zip"))
            }
            Choice(
                stringResource(R.string.import_files),
                read?.let { stringResource(R.string.importing, it) }
                    ?: stringResource(R.string.import_hint),
            ) {
                if (!busy && read == null) importing.launch(arrayOf("*/*"))
            }
            Choice(stringResource(R.string.privacy), "") { open(Route.Privacy) }
            Choice(stringResource(R.string.licences), "") { open(Route.Licences) }
            Choice(stringResource(R.string.bring_back), "") {
                scope.launch {
                    val count = library.restoreDeleted()
                    say(resources.getString(R.string.brought_back, count))
                }
            }
            if (busy)
                Quiet(stringResource(R.string.working), Modifier.padding(top = 10.dp), palette.sun)
        }
        Quiet("Kinora ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 12.dp))
    }
    restoring?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text(stringResource(R.string.restore_question)) },
            text = { Text(stringResource(R.string.restore_detail)) },
            confirmButton = {
                TextButton({
                    restoring = null
                    work {
                        if (!Files.restore(context.applicationContext, uri))
                            say(resources.getString(R.string.restore_failed))
                    }
                }) {
                    Text(stringResource(R.string.restore), color = palette.heart)
                }
            },
            dismissButton = {
                TextButton({ restoring = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun ProfileCard(profile: Profile, change: (Profile) -> Unit) {
    var height by rememberSaveable {
        mutableStateOf(profile.heightCm?.let(::plain).orEmpty())
    }
    var weight by
        rememberSaveable(profile.weightKg) {
            mutableStateOf(profile.weightKg?.toString().orEmpty())
        }
    var born by rememberSaveable { mutableStateOf(profile.birthYear?.toString().orEmpty()) }
    var max by rememberSaveable { mutableStateOf(profile.maxHeartRate?.toString().orEmpty()) }
    val years = LocalDate.now().year.let { it - 110.0..it - 5.0 }
    val next =
        Profile(
            profile.sex,
            numberOf(born, years)?.toInt(),
            numberOf(height, HEIGHTS),
            numberOf(weight, WEIGHTS),
            numberOf(max, RATES)?.toInt(),
            profile.restingHeartRate,
            profile.measuredMaxHeartRate,
        )
    val valid =
        listOf(born to years, height to HEIGHTS, weight to WEIGHTS, max to RATES).all {
            (text, range) ->
            text.isBlank() || numberOf(text, range) != null
        }
    Card(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.about_you), style = Type.title)
        Quiet(stringResource(R.string.about_you_hint), Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            FilterChip(
                profile.sex == Sex.FEMALE,
                { change(next.copy(sex = Sex.FEMALE)) },
                { Text(stringResource(R.string.female)) },
            )
            FilterChip(
                profile.sex == Sex.MALE,
                { change(next.copy(sex = Sex.MALE)) },
                { Text(stringResource(R.string.male)) },
            )
            FilterChip(
                profile.sex == null,
                { change(next.copy(sex = null)) },
                { Text(stringResource(R.string.not_said)) },
            )
        }
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
            NumberField(stringResource(R.string.born), born, years, Modifier.weight(1f)) {
                born = it
            }
            NumberField(stringResource(R.string.height), height, HEIGHTS, Modifier.weight(1f)) {
                height = it
            }
        }
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
            NumberField(stringResource(R.string.weight_kg), weight, WEIGHTS, Modifier.weight(1f)) {
                weight = it
            }
            NumberField(stringResource(R.string.max_heart), max, RATES, Modifier.weight(1f)) {
                max = it
            }
        }
        if (max.isBlank()) {
            val usual = next.usualMaxHeartRate(LocalDate.now().year)
            val measured = profile.measuredMaxHeartRate
            Quiet(
                when {
                    measured != null && measured >= (usual ?: 0) ->
                        stringResource(R.string.max_measured, measured)
                    usual != null -> stringResource(R.string.max_usual, usual)
                    else -> stringResource(R.string.max_unknown)
                },
                Modifier.padding(top = 8.dp),
            )
        }
        if (valid && next != profile) {
            Spacer(Modifier.height(12.dp))
            Pill(stringResource(R.string.save), strong = true) { change(next) }
        }
    }
}

private val HEIGHTS = 80.0..250.0
private val WEIGHTS = 20.0..350.0
private val RATES = 100.0..230.0

@Composable
private fun Choice(title: String, text: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(title)
        if (text.isNotEmpty()) Quiet(text)
    }
}

@Composable
internal fun Toggle(title: String, text: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(on, role = Role.Switch, onValueChange = change)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            if (text.isNotEmpty()) Quiet(text)
        }
        Switch(on, null)
    }
}

private const val POLICY = "https://andiwand.github.io/kinora/privacy/"

/** What is read, what for, and where it goes. Health Connect links here too. */
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val browser = LocalUriHandler.current
    Page(stringResource(R.string.privacy), onBack) {
        for ((title, text) in
            listOf(
                R.string.privacy_kept to R.string.privacy_kept_hint,
                R.string.privacy_watch to R.string.privacy_watch_hint,
                R.string.privacy_health to R.string.privacy_health_hint,
                R.string.privacy_map to R.string.privacy_map_hint,
                R.string.privacy_weather to R.string.privacy_weather_hint,
            )) Card(Modifier.fillMaxWidth()) {
            Text(stringResource(title), style = Type.title)
            Quiet(stringResource(text), Modifier.padding(top = 4.dp))
        }
        // Without a browser nothing opens, and the address can still be read.
        Card(Modifier.fillMaxWidth(), { runCatching { browser.openUri(POLICY) } }) {
            Text(stringResource(R.string.privacy_policy), style = Type.title)
            Quiet(POLICY.removePrefix("https://"), Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
fun StrapScreen(library: Library, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by library.settings.data.collectAsState()
    val found = remember { mutableStateListOf<Nearby>() }
    val permission = rememberPermission(PERMISSIONS_BLUETOOTH)
    val bluetooth = bluetoothOn()
    LaunchedEffect(permission.granted, bluetooth) {
        if (permission.granted && bluetooth)
            Straps(context).nearby().collect { new ->
                if (found.none { it.address == new.address }) found += new
            }
    }
    Page(stringResource(R.string.strap), onBack) {
        Card(Modifier.fillMaxWidth()) {
            Quiet(stringResource(R.string.strap_hint))
            if (!permission.granted) {
                Spacer(Modifier.height(14.dp))
                Pill(
                    stringResource(R.string.allow_bluetooth),
                    strong = true,
                    onClick = permission.ask,
                )
            }
        }
        if (permission.granted)
            Card(Modifier.fillMaxWidth()) {
                if (!bluetooth) Quiet(stringResource(R.string.bluetooth_off))
                else if (found.isEmpty()) Quiet(stringResource(R.string.searching))
                for (strap in found) Choice(
                    strap.name,
                    if (strap.address == settings.strapAddress) stringResource(R.string.in_use)
                    else stringResource(R.string.tap_to_use),
                ) {
                    library.settings.change {
                        it.copy(strapAddress = strap.address, strapName = strap.name)
                    }
                    onBack()
                }
            }
        if (settings.strapAddress != null)
            Pill(stringResource(R.string.strap_forget, settings.strapName ?: "")) {
                library.settings.change { it.copy(strapAddress = null, strapName = null) }
            }
    }
}

/** The electronic shifting of the bike: finds it, and shows what it says. */
@Composable
fun ShifterScreen(library: Library, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by library.settings.data.collectAsState()
    val found = remember { mutableStateListOf<Nearby>() }
    val permission = rememberPermission(PERMISSIONS_BLUETOOTH)
    val bluetooth = bluetoothOn()
    val now = shifterNow(settings.shifterAddress != null && permission.granted)
    LaunchedEffect(permission.granted, bluetooth) {
        if (permission.granted && bluetooth)
            Shifters(context).nearby().collect { new ->
                if (found.none { it.address == new.address }) found += new
            }
    }
    Page(stringResource(R.string.shifter), onBack) {
        Card(Modifier.fillMaxWidth()) {
            Quiet(stringResource(R.string.shifter_hint))
            if (!permission.granted) {
                Spacer(Modifier.height(14.dp))
                Pill(
                    stringResource(R.string.allow_bluetooth),
                    strong = true,
                    onClick = permission.ask,
                )
            }
        }
        if (settings.shifterAddress != null && permission.granted)
            Card(Modifier.fillMaxWidth()) {
                Text(settings.shifterName.orEmpty(), style = Type.title)
                Quiet(shifterState(now), Modifier.padding(top = 4.dp))
                if (now.connected)
                    Quiet(
                        now.gears?.let { stringResource(R.string.shifter_gear, Format.gears(it)) }
                            ?: stringResource(R.string.shifter_shift_once),
                        Modifier.padding(top = 4.dp),
                    )
                for (shifter in now.shifters) Quiet(
                    stringResource(
                        when (shifter.charge) {
                            CellCharge.HIGH -> R.string.shifter_cell_high
                            CellCharge.MEDIUM -> R.string.shifter_cell_medium
                            CellCharge.LOW -> R.string.shifter_cell_low
                            null -> R.string.shifter_cell_unknown
                        },
                        shifterSide(shifter),
                    ),
                    Modifier.padding(top = 4.dp),
                )
            }
        val others = found.filter { it.address != settings.shifterAddress }
        if (permission.granted && (settings.shifterAddress == null || others.isNotEmpty()))
            Card(Modifier.fillMaxWidth()) {
                if (!bluetooth) Quiet(stringResource(R.string.shifter_bluetooth_off))
                else if (others.isEmpty()) Quiet(stringResource(R.string.searching))
                for (shifter in others) Choice(
                    shifter.name,
                    stringResource(R.string.tap_to_use),
                ) {
                    library.settings.change {
                        it.copy(shifterAddress = shifter.address, shifterName = shifter.name)
                    }
                }
            }
        if (settings.shifterAddress != null)
            Pill(stringResource(R.string.strap_forget, settings.shifterName ?: "")) {
                library.settings.change { it.copy(shifterAddress = null, shifterName = null) }
            }
    }
}

/** What the shifting says while the page is on the screen and [wanted]. */
@Composable
internal fun shifterNow(wanted: Boolean): ShifterNow {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by
        produceState(ShifterNow(), wanted) {
            value = ShifterNow()
            if (wanted)
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    ShifterLink.now(context).collect { value = it }
                }
        }
    return now
}

@Composable
internal fun shifterState(now: ShifterNow): String {
    val battery = now.battery
    val low = now.shifters.firstOrNull { it.charge == CellCharge.LOW }
    return when {
        now.wrong -> stringResource(R.string.shifter_wrong)
        !now.connected -> stringResource(R.string.shifter_searching)
        battery != null && battery <= SHIFTER_LOW -> stringResource(R.string.shifter_low, battery)
        low != null -> stringResource(R.string.shifter_cell_low, shifterSide(low))
        battery == null -> stringResource(R.string.shifter_ready)
        else -> stringResource(R.string.shifter_battery, battery)
    }
}

@Composable
private fun shifterSide(shifter: WirelessShifter) =
    stringResource(
        when (shifter.side) {
            WirelessShifter.Side.LEFT -> R.string.shifter_left
            WirelessShifter.Side.RIGHT -> R.string.shifter_right
            null -> R.string.shifter_other
        }
    )

/** Connected, and no battery that needs something before the ride. */
internal fun shifterFine(now: ShifterNow) =
    now.connected &&
        (now.battery ?: 100) > SHIFTER_LOW &&
        now.shifters.none { it.charge == CellCharge.LOW }

/** Percent. From here on the app says to charge it. */
internal const val SHIFTER_LOW = 20

/** The first start: what Kinora needs, and why, one tap for all of it. */
@Composable
fun WelcomeScreen(library: Library) {
    val context = LocalContext.current
    fun done() {
        library.settings.change { it.copy(welcomed = true) }
        // This page is gone at once, and its scope with it.
        (context.applicationContext as KinoraApp).scope.launch { PhoneSteps.read(context, 9) }
    }
    val permission =
        rememberPermission(PERMISSIONS_STEPS + PERMISSIONS_LOCATION + PERMISSIONS_NOTIFY) { done() }
    Box(Modifier.fillMaxSize().background(palette.background)) {
        StatusIcons(true)
        Lake(lakeAtNight())
        Column(Modifier.statusBarsPadding().padding(start = 32.dp, top = 40.dp).width(300.dp)) {
            Text(stringResource(R.string.welcome), style = Type.headline, color = SKY_INK)
        }
        Column(
            Modifier.align(Alignment.BottomCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EDGE)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            Arrangement.spacedBy(GAP),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Reason(
                    stringResource(R.string.why_activity),
                    stringResource(R.string.why_activity_hint),
                )
                Reason(
                    stringResource(R.string.why_location),
                    stringResource(R.string.why_location_hint),
                )
                Reason(
                    stringResource(R.string.why_notify),
                    stringResource(R.string.why_notify_hint),
                )
                Quiet(stringResource(R.string.why_private), Modifier.padding(top = 12.dp))
            }
            Pill(
                stringResource(R.string.welcome_go),
                Modifier.fillMaxWidth().height(64.dp),
                strong = true,
                onClick = permission.ask,
            )
            Pill(stringResource(R.string.welcome_later), Modifier.fillMaxWidth()) { done() }
        }
    }
}

@Composable
private fun Reason(title: String, text: String) =
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(title, style = Type.title)
        Quiet(text)
    }
