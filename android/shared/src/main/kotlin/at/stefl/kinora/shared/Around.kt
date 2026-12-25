package at.stefl.kinora.shared

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.edit
import at.stefl.kinora.core.Daylight
import at.stefl.kinora.core.Moon
import at.stefl.kinora.core.daylight
import at.stefl.kinora.core.moonAt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * What the watch face shows of the world: where the sun is, and when the next alarm rings. Kept on
 * the two devices only.
 */
class Around private constructor(private val context: Context) {
    private val memory: SharedPreferences =
        context.getSharedPreferences("around", Context.MODE_PRIVATE)

    /** Latitude and longitude to a tenth of a degree, about ten kilometres. That is enough here. */
    val place: Pair<Float, Float>?
        get() =
            if (!memory.contains("latitude")) null
            else memory.getFloat("latitude", 0f) to memory.getFloat("longitude", 0f)

    /** When somebody was at [place]. */
    val placeTime: Long
        get() = memory.getLong("placeTime", 0)

    /** Phone and watch both know places. The newer one counts, so a journey is noticed. */
    fun wasAt(latitude: Float, longitude: Float, time: Long) {
        if (time <= placeTime) return
        memory.edit {
            putFloat("latitude", (latitude * 10).roundToInt() / 10f)
            putFloat("longitude", (longitude * 10).roundToInt() / 10f)
            putLong("placeTime", time)
        }
    }

    /** The next alarm of the phone, on the watch. 0 is none. */
    var phoneAlarm: Long
        get() = memory.getLong("alarm", 0)
        set(value) = memory.edit { putLong("alarm", value) }

    /** The next alarm of this device, or 0. */
    val ownAlarm: Long
        get() = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime ?: 0

    /** The one that rings first within a day. A later one would need its weekday. */
    fun nextAlarm(now: Long = System.currentTimeMillis()): Long? =
        listOf(ownAlarm, phoneAlarm).filter { it in now..now + 24 * 3_600_000L }.minOrNull()

    /** Takes the last place the device knows. It never switches the receiver on. */
    @SuppressLint("MissingPermission")
    fun look() {
        val may =
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!may) return
        val manager = context.getSystemService(LocationManager::class.java)
        manager.allProviders
            .mapNotNull { manager.getLastKnownLocation(it) }
            .maxByOrNull { it.time }
            ?.let { wasAt(it.latitude.toFloat(), it.longitude.toFloat(), it.time) }
    }

    /** Without a known place the day is twelve hours long. */
    fun daylight(date: LocalDate = LocalDate.now()): Daylight =
        place?.let { (latitude, longitude) ->
            daylight(date, latitude.toDouble(), longitude.toDouble(), ZoneId.systemDefault())
        } ?: Daylight(6.0, 18.0)

    fun moon(now: Instant = Instant.now()): Moon =
        place?.let { (latitude, longitude) ->
            moonAt(now, latitude.toDouble(), longitude.toDouble(), ZoneId.systemDefault())
        } ?: moonAt(now)

    companion object {
        @SuppressLint("StaticFieldLeak") // It is the one of the application.
        @Volatile
        private var one: Around? = null

        fun of(context: Context): Around =
            one
                ?: synchronized(this) {
                    one ?: Around(context.applicationContext).also { one = it }
                }
    }
}
