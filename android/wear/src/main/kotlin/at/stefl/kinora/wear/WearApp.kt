package at.stefl.kinora.wear

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Sync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

const val CHANNEL_RECORDING = "recording"
const val CHANNEL_NOTICED = "noticed"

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
                )
            )
        scope.launch {
            // A workout that was cut off is still on the disk.
            Library.of(context).adopt()
            Passive.register(context)
            Sync(context).catchUp()
            Sync(context).sendRecordings()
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
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) Passive.closeSleep(context)
            Passive.register(context)
            pending.finish()
        }
    }
}
