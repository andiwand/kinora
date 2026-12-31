package at.stefl.kinora.shared

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Sex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SettingsData(
    val profile: Profile = Profile(),
    val stepGoal: Int = 10_000,
    val movingGoal: Int = 60,
    val floorGoal: Int = 10,
    val weekGoalKm: Int = 20,
    val sleepGoalMinutes: Int = 8 * 60,
    val splitBuzz: Boolean = true,
    val splitVoice: Boolean = false,
    val onlineMap: Boolean = true,
    /** Walks and runs nobody recorded become workouts without a question. */
    val addNoticed: Boolean = true,
    val strapAddress: String? = null,
    val strapName: String? = null,
    /** On the watch: the strap also gives the heart rate of the day, not only of a workout. */
    val strapAlways: Boolean = true,
    val scaleAddress: String? = null,
    val scaleName: String? = null,
    val healthConnect: Boolean = false,
    val welcomed: Boolean = false,
    /** Kilocalories to eat more (or less) than one uses. */
    val foodDifference: Int = 0,
    val trackFood: Boolean = true,
    /** Workouts to follow that the user made, one line each as in spec/plan.md. */
    val workouts: List<String> = emptyList(),
    /** The one of them that is chosen when nothing else is planned. */
    val usualWorkout: String? = null,
    /** The plan that is followed: "<days since 1970> <workout>" in each line. */
    val agenda: List<String> = emptyList(),
    /** Asks the internet for the weather and the place of a workout. */
    val askWeather: Boolean = false,
    /** The electronic shifting of the bike. */
    val shifterAddress: String? = null,
    val shifterName: String? = null,
)

private fun lines(text: String?) = text?.lines().orEmpty().filter { it.isNotBlank() }

/** The settings, in a plain preferences file so that they survive an update of the database. */
class Settings private constructor(private val preferences: SharedPreferences) {
    private val state = MutableStateFlow(read())
    val data: StateFlow<SettingsData> = state

    // Held here because the system only keeps a weak reference.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        synchronized(this) { state.value = read() }
    }

    init {
        preferences.registerOnSharedPreferenceChangeListener(listener)
    }

    /**
     * One at a time: the screen, the scale and the other device may all want to change something.
     */
    fun change(change: (SettingsData) -> SettingsData) =
        synchronized(this) { write(change(state.value)) }

    private fun read() =
        SettingsData().let { d ->
            fun int(key: String) = preferences.getInt(key, 0).takeIf { it > 0 }
            fun float(key: String) =
                // By way of the text, or 72.4 comes back as 72.4000015.
                preferences.getFloat(key, 0f).takeIf { it > 0 }?.toString()?.toDouble()
            fun flag(key: String, default: Boolean) = preferences.getBoolean(key, default)
            SettingsData(
                Profile(
                    preferences.getString("sex", null)?.let { s ->
                        Sex.entries.firstOrNull { it.name == s }
                    },
                    int("birthYear"),
                    float("height"),
                    float("weight"),
                    int("maxHeartRate"),
                    int("restingHeartRate"),
                    int("measuredMaxHeartRate"),
                ),
                int("stepGoal") ?: d.stepGoal,
                int("movingGoal") ?: d.movingGoal,
                int("floorGoal") ?: d.floorGoal,
                int("weekGoal") ?: d.weekGoalKm,
                int("sleepGoal") ?: d.sleepGoalMinutes,
                flag("splitBuzz", d.splitBuzz),
                flag("splitVoice", d.splitVoice),
                flag("onlineMap", d.onlineMap),
                flag("addNoticed", d.addNoticed),
                preferences.getString("strapAddress", null),
                preferences.getString("strapName", null),
                flag("strapAlways", d.strapAlways),
                preferences.getString("scaleAddress", null),
                preferences.getString("scaleName", null),
                flag("healthConnect", d.healthConnect),
                flag("welcomed", d.welcomed),
                preferences.getInt("foodDifference", 0),
                flag("trackFood", d.trackFood),
                lines(preferences.getString("workouts", null)),
                preferences.getString("usualWorkout", null),
                lines(preferences.getString("agenda", null)),
                flag("askWeather", d.askWeather),
                preferences.getString("shifterAddress", null),
                preferences.getString("shifterName", null),
            )
        }

    private fun write(d: SettingsData) {
        preferences.edit {
            putString("sex", d.profile.sex?.name)
            putInt("birthYear", d.profile.birthYear ?: 0)
            putFloat("height", d.profile.heightCm?.toFloat() ?: 0f)
            putFloat("weight", d.profile.weightKg?.toFloat() ?: 0f)
            putInt("maxHeartRate", d.profile.maxHeartRate ?: 0)
            putInt("restingHeartRate", d.profile.restingHeartRate ?: 0)
            putInt("measuredMaxHeartRate", d.profile.measuredMaxHeartRate ?: 0)
            putInt("stepGoal", d.stepGoal)
            putInt("movingGoal", d.movingGoal)
            putInt("floorGoal", d.floorGoal)
            putInt("weekGoal", d.weekGoalKm)
            putInt("sleepGoal", d.sleepGoalMinutes)
            putBoolean("splitBuzz", d.splitBuzz)
            putBoolean("splitVoice", d.splitVoice)
            putBoolean("onlineMap", d.onlineMap)
            putBoolean("addNoticed", d.addNoticed)
            putString("strapAddress", d.strapAddress)
            putString("strapName", d.strapName)
            putBoolean("strapAlways", d.strapAlways)
            putString("scaleAddress", d.scaleAddress)
            putString("scaleName", d.scaleName)
            putBoolean("healthConnect", d.healthConnect)
            putBoolean("welcomed", d.welcomed)
            putInt("foodDifference", d.foodDifference)
            putBoolean("trackFood", d.trackFood)
            putString("workouts", d.workouts.joinToString("\n"))
            putString("usualWorkout", d.usualWorkout)
            putString("agenda", d.agenda.joinToString("\n"))
            putBoolean("askWeather", d.askWeather)
            putString("shifterAddress", d.shifterAddress)
            putString("shifterName", d.shifterName)
        }
        state.value = d
    }

    /** What the watch needs to know, as text. The [weight] may come from elsewhere. */
    fun forWatch(weight: Double?): Map<String, String> =
        state.value.run {
            buildMap {
                profile.sex?.let { put("sex", it.name) }
                profile.birthYear?.let { put("birthYear", "$it") }
                profile.heightCm?.let { put("height", "$it") }
                weight?.let { put("weight", "$it") }
                profile.maxHeartRate?.let { put("maxHeartRate", "$it") }
                profile.restingHeartRate?.let { put("restingHeartRate", "$it") }
                profile.measuredMaxHeartRate?.let { put("measuredMaxHeartRate", "$it") }
                put("stepGoal", "$stepGoal")
                put("movingGoal", "$movingGoal")
                put("floorGoal", "$floorGoal")
                put("weekGoal", "$weekGoalKm")
                put("splitBuzz", "$splitBuzz")
                put("splitVoice", "$splitVoice")
                put("workouts", workouts.joinToString("\n"))
                put("usualWorkout", usualWorkout.orEmpty())
                put("agenda", agenda.joinToString("\n"))
                strapAddress?.let { put("strapAddress", it) }
                strapName?.let { put("strapName", it) }
            }
        }

    /** The same message again changes nothing: the watch may have a strap of its own since. */
    fun fromPhone(values: Map<String, String>) = synchronized(this) { follow(values) }

    private fun follow(values: Map<String, String>) {
        val message = values.toSortedMap().toString().hashCode()
        if (preferences.contains(MESSAGE) && preferences.getInt(MESSAGE, 0) == message) return
        // Another goal must not bring back a strap that was changed here since.
        val strap = values["strapAddress"]
        val own = state.value.strapAddress
        val changed =
            if (preferences.contains(PHONE_STRAP))
                strap.orEmpty() != preferences.getString(PHONE_STRAP, null)
            else own == null || !preferences.contains(MESSAGE)
        change { d ->
            val new = d.with(values)
            if (strap == null || !changed) new
            else new.copy(strapAddress = strap, strapName = values["strapName"])
        }
        preferences.edit {
            putInt(MESSAGE, message)
            // Also none, so that the same strap chosen again is news.
            putString(PHONE_STRAP, strap.orEmpty())
        }
    }

    private fun SettingsData.with(values: Map<String, String>): SettingsData {
        val d = this
        return copy(
            profile =
                Profile(
                    values["sex"]?.let { s -> Sex.entries.firstOrNull { it.name == s } },
                    values["birthYear"]?.toIntOrNull(),
                    values["height"]?.toDoubleOrNull(),
                    values["weight"]?.toDoubleOrNull(),
                    values["maxHeartRate"]?.toIntOrNull(),
                    values["restingHeartRate"]?.toIntOrNull(),
                    values["measuredMaxHeartRate"]?.toIntOrNull(),
                ),
            stepGoal = values["stepGoal"]?.toIntOrNull() ?: d.stepGoal,
            movingGoal = values["movingGoal"]?.toIntOrNull() ?: d.movingGoal,
            floorGoal = values["floorGoal"]?.toIntOrNull() ?: d.floorGoal,
            weekGoalKm = values["weekGoal"]?.toIntOrNull() ?: d.weekGoalKm,
            splitBuzz = values["splitBuzz"]?.toBoolean() ?: d.splitBuzz,
            splitVoice = values["splitVoice"]?.toBoolean() ?: d.splitVoice,
            workouts = values["workouts"]?.let(::lines) ?: d.workouts,
            usualWorkout =
                if ("usualWorkout" in values) values["usualWorkout"]?.takeIf { it.isNotEmpty() }
                else d.usualWorkout,
            agenda = values["agenda"]?.let(::lines) ?: d.agenda,
        )
    }

    companion object {
        const val FILE = "settings"
        private const val MESSAGE = "message"
        private const val PHONE_STRAP = "phoneStrap"
        @Volatile private var instance: Settings? = null

        fun of(context: Context): Settings =
            instance
                ?: synchronized(this) {
                    instance
                        ?: Settings(
                                context.applicationContext.getSharedPreferences(
                                    FILE,
                                    Context.MODE_PRIVATE,
                                )
                            )
                            .also { instance = it }
                }
    }
}
