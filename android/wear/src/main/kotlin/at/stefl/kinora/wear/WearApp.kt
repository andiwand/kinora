package at.stefl.kinora.wear

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import at.stefl.kinora.shared.Around
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.StrapLink
import at.stefl.kinora.shared.Sync
import at.stefl.kinora.shared.SyncService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

const val CHANNEL_RECORDING = "recording"
const val CHANNEL_NOTICED = "noticed"
const val CHANNEL_STRAP = "strap"

class WearApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val context: Context = this
        getSystemService(NotificationManager::class.java)
            .createNotificationChannels(
                listOf(
                    NotificationChannel(
                        CHANNEL_RECORDING,
                        context.getString(R.string.channel_recording),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                    NotificationChannel(
                        CHANNEL_NOTICED,
                        context.getString(R.string.channel_noticed),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ),
                    NotificationChannel(
                        CHANNEL_STRAP,
                        context.getString(R.string.strap),
                        NotificationManager.IMPORTANCE_MIN,
                    ),
                )
            )
        Links.follow(context)
        scope.launch {
            // A workout that was cut off is still on the disk.
            Library.of(context).adopt()
            Passive.register(context)
            Sync(context) { Sources.refreshAround(context) }.catchUp()
            Sync(context).sendRecordings()
        }
        scope.launch {
            Library.of(context)
                .settings
                .data
                .map { it.strapAddress to it.strapAlways }
                .distinctUntilChanged()
                .collect { StrapFinder.update(context) }
        }
    }

    private var refreshedAt = 0L

    /** Called when the app is opened. Not on the thread that draws, and not each time. */
    fun refresh() {
        val now = SystemClock.elapsedRealtime()
        if (refreshedAt != 0L && now - refreshedAt < 5 * 60_000) return
        refreshedAt = now
        val context: Context = this
        scope.launch {
            // The screen comes first.
            delay(1500)
            Library.of(context).adopt()
            Sync(context).sendRecordings()
            Passive.register(context)
            Around.of(context).look()
            Sources.refreshAround(context)
            Library.of(context).review()
            Sync(context).sendDays()
            StrapFinder.update(context)
        }
    }

    companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

/**
 * A restart ends the passive listening, and an update may too. Starting the app begins it again.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (
            intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
        )
            return
        val pending = goAsync()
        WearApp.scope.launch {
            try {
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) Passive.closeSleep(context)
                // Right after the start Health Services may not answer yet.
                WorkManager.getInstance(context)
                    .enqueueUniqueWork(
                        "register",
                        ExistingWorkPolicy.REPLACE,
                        OneTimeWorkRequestBuilder<RegisterWorker>()
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                            .build(),
                    )
            } finally {
                pending.finish()
            }
        }
    }
}

class RegisterWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        if (Passive.register(applicationContext) || runAttemptCount > 6) Result.success()
        else Result.retry()
}

/** The phone may ask for the strap. It comes back by itself when the time is over. */
class WatchSyncService : SyncService() {
    override fun aroundChanged() = Sources.refreshAround(applicationContext)

    override fun lend(lengthMs: Long) {
        StrapLink.lend(lengthMs)
        val context: Context = applicationContext
        WearApp.scope.launch {
            delay(lengthMs + 1000)
            if (!StrapLink.lent) StrapFinder.update(context)
        }
    }
}
