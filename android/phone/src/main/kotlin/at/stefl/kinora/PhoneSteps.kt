package at.stefl.kinora

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.Source
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.firstMinute
import at.stefl.kinora.shared.toRow
import at.stefl.kinora.shared.wait
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.fitness.FitnessLocal
import com.google.android.gms.fitness.LocalRecordingClient
import com.google.android.gms.fitness.data.LocalDataType
import com.google.android.gms.fitness.data.LocalField
import com.google.android.gms.fitness.request.LocalDataReadRequest
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * The steps this phone counts, day and night, without costing battery. The Recording API of Play
 * services keeps them for ten days on the device, without an account. We fetch them now and then.
 */
object PhoneSteps {
    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED

    // Checked by allowed().
    @SuppressLint("MissingPermission")
    suspend fun read(context: Context, days: Long = 2) {
        val services =
            GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(
                    context,
                    LocalRecordingClient.LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE,
                )
        if (!allowed(context) || services != ConnectionResult.SUCCESS) return
        val client = FitnessLocal.getLocalRecordingClient(context)
        try {
            client.subscribe(LocalDataType.TYPE_STEP_COUNT_DELTA).wait()
            client.subscribe(LocalDataType.TYPE_DISTANCE_DELTA).wait()
            for (back in 0..days) {
                val date = LocalDate.now().minusDays(back)
                val from = date.firstMinute()
                val to = minOf(date.plusDays(1).firstMinute(), System.currentTimeMillis() / 60_000)
                if (to <= from) continue
                val request =
                    LocalDataReadRequest.Builder()
                        .aggregate(LocalDataType.TYPE_STEP_COUNT_DELTA)
                        .aggregate(LocalDataType.TYPE_DISTANCE_DELTA)
                        .bucketByTime(1, TimeUnit.MINUTES)
                        .setTimeRange(from, to, TimeUnit.MINUTES)
                        .build()
                val minutes =
                    client.readData(request).wait().buckets.mapNotNull { bucket ->
                        var steps = 0
                        var metres = 0.0
                        for (point in bucket.dataSets.flatMap { it.dataPoints }) {
                            when (point.dataType) {
                                LocalDataType.TYPE_STEP_COUNT_DELTA ->
                                    steps += point.getValue(LocalField.FIELD_STEPS).asInt()
                                LocalDataType.TYPE_DISTANCE_DELTA ->
                                    metres += point.getValue(LocalField.FIELD_DISTANCE).asFloat()
                            }
                        }
                        if (steps == 0) null
                        else
                            Minute(
                                bucket.getStartTime(TimeUnit.MINUTES),
                                Source.PHONE,
                                steps,
                                metres = metres,
                            )
                    }
                Library.of(context).store.putMinutes(minutes.map { it.toRow() })
            }
        } catch (e: ApiException) {
            Log.w("Kinora", "steps of the phone: ${e.statusCode}")
        }
    }
}
