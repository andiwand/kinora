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
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Sync
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

const val CHANNEL_RECORDING = "recording"

class KinoraApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        val context: Context = this
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL_RECORDING,
                    context.getString(R.string.channel_recording),
                    NotificationManager.IMPORTANCE_LOW,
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
            Library.of(context).adopt(RecordService.current.value?.info?.id)
            refresh(context)
        }
        scope.launch {
            // The watch follows the goals and the profile of the phone.
            Library.of(context).settings.data.drop(1).collect {
                Sync(context).sendSettings()
            }
        }
    }
}

/** Brings everything up to date that doesn't come by itself. */
suspend fun refresh(context: Context) {
    val library = Library.of(context)
    PhoneSteps.read(context)
    if (library.settings.data.value.healthConnect) HealthDoor(context).exchange()
    library.review()
    TodayWidget().updateAll(context)
}

class RefreshWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        refresh(applicationContext)
        return Result.success()
    }
}
