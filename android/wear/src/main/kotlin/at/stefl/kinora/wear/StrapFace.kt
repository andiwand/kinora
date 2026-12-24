package at.stefl.kinora.wear

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import at.stefl.kinora.shared.StrapLink
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Brings the heart rate of the strap to the watch face, for as long as something uses the strap.
 */
object StrapFace {
    /** How long a value stays on the face when no other one comes, in case the app dies. */
    const val VALID_MS = 180_000L
    private const val RENEW_MS = 120_000L

    private val users = AtomicInteger()
    private var shown: Int? = null
    private var shownAt = -RENEW_MS

    /** What the face may show now. The settings also listen to the strap, but that is no use. */
    val rate: Int?
        get() = StrapLink.now.value.rate.takeIf { users.get() > 0 }

    /** On the main thread, until it is cancelled. Each update costs battery, so there are few. */
    suspend fun follow(context: Context) {
        users.incrementAndGet()
        try {
            StrapLink.now
                .map { it.rate }
                .distinctUntilChanged()
                .combine(screenOn(context)) { rate, _ -> rate }
                .collectLatest { rate ->
                    while (true) {
                        val awake = context.getSystemService(PowerManager::class.java).isInteractive
                        val pause =
                            when {
                                // Whether there is a strap at all is always news.
                                (rate == null) != (shown == null) -> 0
                                rate == null -> awaitCancellation()
                                rate == shown -> RENEW_MS
                                awake -> 5_000
                                else -> 60_000
                            }
                        delay(shownAt + pause - SystemClock.elapsedRealtime())
                        shown = rate
                        shownAt = SystemClock.elapsedRealtime()
                        refresh(context)
                    }
                }
        } finally {
            if (users.decrementAndGet() == 0) {
                shown = null
                refresh(context)
            }
        }
    }

    private fun screenOn(context: Context): Flow<Unit> = callbackFlow {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    trySend(Unit)
                }
            }
        trySend(Unit)
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        awaitClose { context.unregisterReceiver(receiver) }
    }

    private fun refresh(context: Context) =
        ComplicationDataSourceUpdateRequester.create(
                context,
                ComponentName(context, StrapSource::class.java),
            )
            .requestUpdateAll()
}
