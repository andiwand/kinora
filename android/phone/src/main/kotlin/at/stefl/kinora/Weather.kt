package at.stefl.kinora

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.util.Log
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.SurroundingsRow
import at.stefl.kinora.shared.WorkoutRow
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/**
 * The weather and the place of a workout, from the internet. Only when the user switched it on, and
 * nobody is told more than what the question needs: a place to about ten kilometres for the
 * weather, to about one for its name.
 */
object Weather {
    const val ORIGIN = "open-meteo"

    /** Asks for what isn't known yet, and keeps it. */
    suspend fun ask(context: Context, row: WorkoutRow, latitude: Double, longitude: Double) {
        val library = Library.of(context)
        val known = library.surroundings(row)
        val time = row.startedAt + row.durationMs / 2
        val sky = if (known?.celsius == null) weather(time, latitude, longitude) else null
        val place = if (known?.place == null) place(context, latitude, longitude) else null
        if (sky == null && place == null) return
        val base = known ?: SurroundingsRow(time, origin = ORIGIN)
        library.store.putSurroundings(
            listOf(
                if (sky == null) base.copy(place = place)
                else sky.copy(time = base.time, place = base.place ?: place)
            )
        )
    }

    private suspend fun weather(time: Long, latitude: Double, longitude: Double): SurroundingsRow? =
        withContext(Dispatchers.IO) {
            val day = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).toLocalDate()
            // The archive is some days behind, and the forecast forgets after three months.
            val old = System.currentTimeMillis() - time > 60 * 24 * 3_600_000L
            val address =
                (if (old) "https://archive-api.open-meteo.com/v1/archive"
                else "https://api.open-meteo.com/v1/forecast") +
                    String.format(
                        Locale.ROOT,
                        "?latitude=%.1f&longitude=%.1f",
                        latitude,
                        longitude,
                    ) +
                    "&start_date=$day&end_date=$day&timeformat=unixtime&wind_speed_unit=ms" +
                    "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m," +
                    "wind_speed_10m,weather_code"
            try {
                val hourly = JSONObject(load(address)).getJSONObject("hourly")
                val times = hourly.getJSONArray("time")
                val at =
                    (0 until times.length()).minByOrNull { abs(times.getLong(it) * 1000 - time) }
                        ?: return@withContext null
                fun value(name: String) =
                    hourly.getJSONArray(name).let { if (it.isNull(at)) null else it.getDouble(at) }
                SurroundingsRow(
                    time,
                    value("temperature_2m") ?: return@withContext null,
                    value("apparent_temperature"),
                    value("relative_humidity_2m"),
                    value("wind_speed_10m"),
                    value("weather_code")?.toInt(),
                    origin = ORIGIN,
                )
            } catch (e: IOException) {
                Log.i("Kinora", "no weather: ${e.javaClass.simpleName}")
                null
            } catch (e: JSONException) {
                Log.i("Kinora", "no weather: ${e.javaClass.simpleName}")
                null
            }
        }

    private fun load(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        // Not the model of the phone, which is what would be there else.
        connection.setRequestProperty("User-Agent", "Kinora")
        try {
            if (connection.responseCode != 200) throw IOException("${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun place(context: Context, latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        fun rounded(value: Double) = Math.round(value * 100) / 100.0
        val address =
            withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<Address?> { waiting ->
                    Geocoder(context)
                        .getFromLocation(
                            rounded(latitude),
                            rounded(longitude),
                            1,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (waiting.isActive) waiting.resume(addresses.firstOrNull())
                                }

                                override fun onError(message: String?) {
                                    if (waiting.isActive) waiting.resume(null)
                                }
                            },
                        )
                }
            }
        return address?.run { locality ?: subAdminArea ?: adminArea ?: countryName }
    }
}
