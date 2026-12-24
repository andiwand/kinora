package at.stefl.kinora

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import at.stefl.kinora.shared.Sync
import kotlinx.coroutines.launch

/** An alarm was set, changed or has rung: the watch face shows the next one. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED) return
        val app = context.applicationContext as KinoraApp
        val pending = goAsync()
        app.scope.launch {
            try {
                Sync(app).sendAround()
            } finally {
                pending.finish()
            }
        }
    }
}
