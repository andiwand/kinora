package at.stefl.kinora.wear

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.health.services.client.HealthServices
import androidx.health.services.client.HealthServicesException
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.IntervalDataPoint
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityInfo
import androidx.health.services.client.data.UserActivityState
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.setPassiveListenerService
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.detect
import at.stefl.kinora.core.mostlyAtOnce
import at.stefl.kinora.core.spread
import at.stefl.kinora.shared.AsleepRow
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Sync
import at.stefl.kinora.shared.nowMinute
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** What the watch notices all day: the system collects it anyway and brings it in bundles. */
object Passive {
    private val TYPES =
        setOf(
            DataType.STEPS,
            DataType.FLOORS,
            DataType.DISTANCE,
            DataType.CALORIES,
            DataType.HEART_RATE_BPM,
        )

    /** Whether there is nothing left to do. */
    suspend fun register(context: Context): Boolean {
        val active = context.may(Manifest.permission.ACTIVITY_RECOGNITION)
        // Asking for more than is allowed all the time would lose everything, the steps too.
        val heart = context.may(PERMISSION_HEART) && context.may(PERMISSION_BACKGROUND)
        if (!active && !heart) return true
        val client = HealthServices.getClient(context).passiveMonitoringClient
        try {
            val able = client.getCapabilities().supportedDataTypesPassiveMonitoring
            val wanted = TYPES.filter {
                it in able && if (it == DataType.HEART_RATE_BPM) heart else active
            }
            client.setPassiveListenerService(
                PassiveService::class.java,
                PassiveListenerConfig.builder()
                    .setDataTypes(wanted.toSet())
                    .setShouldUserActivityInfoBeRequested(active)
                    .build(),
            )
            return true
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "passive listening", e)
            return false
        } catch (e: SecurityException) {
            // Refused, or taken back in the settings of the system.
            Log.w("Kinora", "passive listening", e)
            return true
        }
    }

    /**
     * The watch went off while its wearer slept. Nobody knows when they woke up, so the sleep ends
     * with the last thing that was measured.
     */
    suspend fun closeSleep(context: Context) {
        val memory = context.getSharedPreferences(MEMORY, Context.MODE_PRIVATE)
        val since = memory.getLong(ASLEEP_SINCE, 0)
        if (since == 0L) return
        val store = Library.of(context).store
        val last = store.lastMinute("w") ?: 0
        if (last > since) store.putAsleep(listOf(AsleepRow(since, last)))
        memory.edit { remove(ASLEEP_SINCE) }
    }
}

/** What has to outlive the process. */
private const val MEMORY = "passive"
private const val ASLEEP_SINCE = "asleepSince"

class PassiveService : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        val minutes = mutableListOf<Minute>()
        fun <T : Number> each(points: List<IntervalDataPoint<T>>, make: (Long, Double) -> Minute) {
            for (p in points) {
                val from = p.getStartInstant(boot).toEpochMilli()
                val to = p.getEndInstant(boot).toEpochMilli()
                for ((minute, part) in spread(from, to, p.value.toDouble())) minutes +=
                    make(minute, part)
            }
        }
        for (p in dataPoints.getData(DataType.STEPS)) {
            val from = p.getStartInstant(boot).toEpochMilli()
            for ((minute, steps) in
                spread(from, p.getEndInstant(boot).toEpochMilli(), p.value.toInt())) minutes +=
                Minute(minute, Source.WATCH, steps)
        }
        each(dataPoints.getData(DataType.FLOORS)) { m, v -> Minute(m, Source.WATCH, floors = v) }
        each(dataPoints.getData(DataType.DISTANCE)) { m, v -> Minute(m, Source.WATCH, metres = v) }
        each(dataPoints.getData(DataType.CALORIES)) { m, v -> Minute(m, Source.WATCH, energy = v) }
        dataPoints
            .getData(DataType.HEART_RATE_BPM)
            .filter { it.value in 25.0..240.0 }
            .groupBy { it.getTimeInstant(boot).toEpochMilli() / 60_000 }
            .forEach { (minute, all) ->
                val rate = all.map { it.value }.average().roundToInt()
                minutes += Minute(minute, Source.WATCH, heartRate = rate)
            }
        if (minutes.isEmpty()) return
        val context: Context = applicationContext
        // The system forgets the data once this returns, so it has to be on the disk by then.
        runBlocking { Library.of(context).addToMinutes(minutes) }
        WearApp.scope.launch {
            Sources.refresh(context)
            notice(context)
            share(context)
        }
    }

    override fun onUserActivityInfoReceived(info: UserActivityInfo) {
        val memory = getSharedPreferences(MEMORY, MODE_PRIVATE)
        val minute = info.stateChangeTime.toEpochMilli() / 60_000
        val since = memory.getLong(ASLEEP_SINCE, 0)
        if (info.userActivityState == UserActivityState.USER_ACTIVITY_ASLEEP) {
            // Somebody who walked in between was awake, and nobody told us.
            val walked =
                since != 0L &&
                    minute > since &&
                    runBlocking {
                        Library.of(applicationContext).store.minutes(since, minute).sumOf {
                            it.steps
                        }
                    } > 100
            if (since == 0L || walked) memory.edit { putLong(ASLEEP_SINCE, minute) }
            return
        }
        if (since == 0L) return
        val context: Context = applicationContext
        if (minute > since)
            runBlocking { Library.of(context).store.putAsleep(listOf(AsleepRow(since, minute))) }
        memory.edit { remove(ASLEEP_SINCE) }
        WearApp.scope.launch {
            Library.of(context).review()
            Sync(context).sendDays()
        }
    }

    override fun onPermissionLost() {
        // With what is still allowed.
        val context: Context = applicationContext
        WearApp.scope.launch { Passive.register(context) }
    }

    /** Gives the phone the day now and then. Each time costs battery. */
    private suspend fun share(context: Context) {
        val memory = getSharedPreferences(MEMORY, MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - memory.getLong(SHARED_AT, 0) in 0..SHARE_EVERY_MS) return
        memory.edit { putLong(SHARED_AT, now) }
        Library.of(context).review()
        Sync(context).sendDays()
        // Switching Bluetooth off and on ends the search.
        if (!StrapService.running) StrapFinder.update(context)
    }

    /** Offers to record a walk or run that is under way. */
    private suspend fun notice(context: Context) {
        if (ExerciseService.current.value != null) return
        val now = nowMinute()
        val memory = getSharedPreferences(MEMORY, MODE_PRIVATE)
        if (now - memory.getLong(NOTICED_AT, 0) in 0..90) return
        val rows = Library.of(context).store.minutes(now - 45, now + 1).filter { it.source == "w" }
        val found = detect(rows.map { it.toMinute() }).lastOrNull() ?: return
        if (now - found.to > 4) return
        val from = found.from * 60_000
        val length = (now - found.from) * 60_000
        val recorded =
            Library.of(context).store.recordingsBetween(from - 24 * 3_600_000L, now * 60_000).any {
                mostlyAtOnce(it.startedAt, it.durationMs, from, length)
            }
        if (recorded) return
        memory.edit { putLong(NOTICED_AT, now) }
        val start =
            PendingIntent.getActivity(
                context,
                1,
                Intent()
                    .setClassName(context, MainActivity.STARTER)
                    .putExtra(MainActivity.SPORT, found.sport.name),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (!context.may(Manifest.permission.POST_NOTIFICATIONS)) return
        context
            .getSystemService(NotificationManager::class.java)
            .notify(
                NOTIFICATION,
                NotificationCompat.Builder(context, CHANNEL_NOTICED)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle(
                        if (found.sport == Sport.RUN) context.getString(R.string.noticed_run)
                        else context.getString(R.string.noticed_walk)
                    )
                    .setContentText(
                        context.getString(R.string.noticed_since, (now - found.from).toInt())
                    )
                    .setContentIntent(start)
                    .addAction(0, context.getString(R.string.record), start)
                    .setAutoCancel(true)
                    .setTimeoutAfter(20 * 60_000L)
                    .build(),
            )
    }

    private companion object {
        const val SHARED_AT = "sharedAt"
        const val NOTICED_AT = "noticedAt"
        const val SHARE_EVERY_MS = 15 * 60_000L
        const val NOTIFICATION = 2
    }
}
