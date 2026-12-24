package at.stefl.kinora

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.wait
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.launch

/**
 * Rides leave no steps. Play services recognise them from the motion of the phone, on the device,
 * and wake us when one begins and ends.
 */
object Rides {
    /** Asking again changes nothing. A reboot forgets it, and the next start of the app asks. */
    // Checked by PhoneSteps.allowed().
    @SuppressLint("MissingPermission")
    suspend fun listen(context: Context) {
        if (!PhoneSteps.allowed(context)) return
        val request =
            ActivityTransitionRequest(
                listOf(
                        ActivityTransition.ACTIVITY_TRANSITION_ENTER,
                        ActivityTransition.ACTIVITY_TRANSITION_EXIT,
                    )
                    .map {
                        ActivityTransition.Builder()
                            .setActivityType(DetectedActivity.ON_BICYCLE)
                            .setActivityTransition(it)
                            .build()
                    }
            )
        val call =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, RideReceiver::class.java),
                // Play services write the result into it.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        try {
            ActivityRecognition.getClient(context)
                .requestActivityTransitionUpdates(request, call)
                .wait()
        } catch (e: ApiException) {
            Log.w("Kinora", "rides: ${e.statusCode}")
        }
    }
}

class RideReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val events = ActivityTransitionResult.extractResult(intent)?.transitionEvents ?: return
        val memory = context.getSharedPreferences("rides", Context.MODE_PRIVATE)
        val rides = mutableListOf<LongRange>()
        for (event in events) {
            val ago = SystemClock.elapsedRealtimeNanos() - event.elapsedRealTimeNanos
            val minute = (System.currentTimeMillis() - ago / 1_000_000) / 60_000
            if (event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER) {
                // Asking for the events again reports a ride under way as a new one.
                if (minute - memory.getLong(SINCE, 0) !in 0..12 * 60)
                    memory.edit(commit = true) { putLong(SINCE, minute) }
            } else {
                val since = memory.getLong(SINCE, 0)
                memory.edit(commit = true) { remove(SINCE) }
                // Longer than that, and the end of an earlier one was missed.
                if (minute - since in 1..12 * 60) rides += since..minute
            }
        }
        if (rides.isEmpty()) return
        val pending = goAsync()
        (context.applicationContext as KinoraApp).scope.launch {
            try {
                for (ride in rides) Library.of(context).noticeRide(ride.first, ride.last)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val SINCE = "since"
    }
}
