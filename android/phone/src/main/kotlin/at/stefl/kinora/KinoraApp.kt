package at.stefl.kinora

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import at.stefl.kinora.shared.Around
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Sync
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

const val CHANNEL_RECORDING = "recording"
const val CHANNEL_CUT_OFF = "cut_off"

class KinoraApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val context: Context = this
        // Before anything opens the database.
        Files.finishRestore(context)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL_RECORDING,
                    context.getString(R.string.channel_recording),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL_CUT_OFF,
                    context.getString(R.string.cut_off),
                    NotificationManager.IMPORTANCE_HIGH,
                )
            )
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork(
                "refresh",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        scope.launch {
            Library.of(context).adopt()
            Sync(context).catchUp()
            refresh(context)
        }
        scope.launch {
            // The watch follows the goals and the profile of the phone. Also at the start, because
            // a backup may just have been restored; the same settings again change nothing.
            Library.of(context)
                .settings
                .data
                .filter { it.welcomed }
                .collect {
                    Sync(context).sendSettings()
                }
        }
    }
}

/** Brings everything up to date that doesn't come by itself. */
suspend fun refresh(context: Context) {
    val library = Library.of(context)
    PhoneSteps.read(context)
    Around.of(context).look()
    Sync(context).sendAround()
    // The weight may be new, from a scale or another app.
    if (library.settings.data.value.welcomed) Sync(context).sendSettings()
    Rides.listen(context)
    if (library.settings.data.value.healthConnect) HealthDoor(context).exchange()
    library.review()
    library.addNoticed()
    library.learnMaximum()
    TodayWidget().updateAll(context)
}

class RefreshWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        refresh(applicationContext)
        return Result.success()
    }
}
