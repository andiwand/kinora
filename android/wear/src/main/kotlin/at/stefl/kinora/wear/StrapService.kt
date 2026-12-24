package at.stefl.kinora.wear

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.ParcelUuid
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import at.stefl.kinora.core.Minute
import at.stefl.kinora.core.MinuteHeart
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Settings
import at.stefl.kinora.shared.StrapEvent
import at.stefl.kinora.shared.StrapLink
import at.stefl.kinora.shared.bluetoothOn
import at.stefl.kinora.shared.mayUseBluetooth
import at.stefl.kinora.shared.shortUuid
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the strap when it is switched on. The Bluetooth chip looks for it by itself, with little
 * power, and wakes the app.
 */
@SuppressLint("MissingPermission")
object StrapFinder {
    private fun wanted(context: Context): Boolean {
        val settings = Settings.of(context).data.value
        return settings.strapAddress != null && settings.strapAlways
    }

    private fun scanner(context: Context): BluetoothLeScanner? =
        context
            .takeIf { it.mayUseBluetooth() && it.bluetoothOn() }
            ?.getSystemService(BluetoothManager::class.java)
            ?.adapter
            ?.bluetoothLeScanner

    private fun answer(context: Context) =
        PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, StrapReceiver::class.java),
            // The system writes into it what it found.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

    /** Begins to look, or stops everything when the user doesn't want it any more. */
    fun update(context: Context) {
        val scanner = scanner(context) ?: return
        val answer = answer(context)
        try {
            scanner.stopScan(answer)
            if (!wanted(context)) {
                context.stopService(Intent(context, StrapService::class.java))
                return
            }
            if (StrapService.running || StrapLink.lent) return
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(shortUuid(0x180D))).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build(),
                answer,
            )
        } catch (e: IllegalStateException) {
            // Switched off this very moment.
            Log.w("Kinora", "looking for the strap", e)
        }
    }

    fun stop(context: Context) {
        try {
            scanner(context)?.stopScan(answer(context))
        } catch (e: IllegalStateException) {
            Log.w("Kinora", "looking for the strap", e)
        }
    }

    /**
     * The same as [isOurs]. A strap that changes its address to stay private is known by its name.
     */
    fun recognise(context: Context, found: ScanResult): Boolean {
        val address = found.device.address
        val settings = Settings.of(context)
        val name = found.scanRecord?.deviceName
        // Such an address begins with the bits 01.
        val private = address.take(2).toIntOrNull(16)?.shr(6) == 1
        val known = settings.data.value.strapAddress
        if (private && known != null && name != null && name == settings.data.value.strapName)
            settings.change { it.copy(strapAddress = address) }
        return isOurs(context, address)
    }

    /** Whether this is the strap of the user, and nothing speaks against using it now. */
    fun isOurs(context: Context, address: String?): Boolean =
        address != null &&
            wanted(context) &&
            !StrapLink.lent &&
            address.equals(Settings.of(context).data.value.strapAddress, ignoreCase = true)
}

/** The scan found a strap. */
class StrapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val found =
            IntentCompat.getParcelableArrayListExtra(
                    intent,
                    android.bluetooth.le.BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT,
                    ScanResult::class.java,
                )
                .orEmpty()
        if (found.none { StrapFinder.recognise(context, it) }) return
        if (StrapService.start(context)) return
        // From the background that is only allowed once a device has connected. So connect first:
        // [StrapConnected] then starts the service, which goes on with this connection. Waiting
        // for it here would keep that very message back.
        StrapFinder.stop(context)
        if (knocking?.isActive == true) return
        val app = context.applicationContext
        knocking =
            WearApp.scope.launch {
                withTimeoutOrNull(20_000) { StrapLink.events(app).collect {} }
                if (!StrapService.running) StrapFinder.update(app)
            }
    }

    private companion object {
        var knocking: Job? = null
    }
}

/** A Bluetooth device has connected. The system allows to start a service for it. */
class StrapConnected : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val device =
            IntentCompat.getParcelableExtra(
                intent,
                BluetoothDevice.EXTRA_DEVICE,
                BluetoothDevice::class.java,
            )
        if (StrapFinder.isOurs(context, device?.address)) StrapService.start(context)
    }
}

/**
 * Takes the heart rate from the strap for as long as it is switched on, for the day and the watch
 * face. A workout uses the same connection.
 */
class StrapService : LifecycleService() {
    private val heart = MinuteHeart()
    private var leaving: Job? = null
    private var shown: Int? = null
    private var shownAt = 0L

    private val screen =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = show(now = true)
        }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION,
                NotificationCompat.Builder(this, CHANNEL_STRAP)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle(getString(R.string.strap_in_use))
                    .setContentIntent(Sources.open(this))
                    .setOngoing(true)
                    .setSilent(true)
                    .build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: SecurityException) {
            return refused(e)
        } catch (e: IllegalStateException) {
            return refused(e)
        }
        if (running) return START_STICKY
        running = true
        StrapFinder.stop(this)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON))
        lifecycleScope.launch { listen() }
        lifecycleScope.launch { StrapLink.now.collect { show(now = false) } }
        return START_STICKY
    }

    private fun refused(e: Exception): Int {
        Log.w("Kinora", "strap", e)
        stopSelf()
        // Found again, it connects first, and then it is allowed.
        StrapFinder.update(this)
        return START_NOT_STICKY
    }

    private suspend fun listen() {
        leaveSoon()
        StrapLink.events(this).collect { event ->
            when (event) {
                is StrapEvent.Connected -> stay()
                is StrapEvent.Beat -> {
                    stay()
                    if (event.beat.contact)
                        heart.add(System.currentTimeMillis(), event.beat.heartRate)?.let {
                            keep(it)
                        }
                }
                StrapEvent.Lost -> {
                    heart.end()?.let { keep(it) }
                    leaveSoon()
                }
            }
        }
    }

    private suspend fun keep(minute: Minute) =
        withContext(NonCancellable) {
            Library.of(this@StrapService).addToMinutes(listOf(minute))
        }

    private fun stay() {
        leaving?.cancel()
        leaving = null
    }

    /** Out of reach for a moment is no reason to stop. */
    private fun leaveSoon() {
        if (leaving != null) return
        leaving = lifecycleScope.launch {
            delay(WAIT_MS)
            stopSelf()
        }
    }

    /** Tells the watch face. Each time costs battery, so only as often as somebody can see it. */
    private fun show(now: Boolean) {
        val rate = StrapLink.now.value.rate
        val at = SystemClock.elapsedRealtime()
        val awake = getSystemService(PowerManager::class.java).isInteractive
        // Whether there is a strap at all is always news.
        val news = (rate == null) != (shown == null)
        if (!now && !news && (rate == shown || at - shownAt < if (awake) 5_000 else 60_000)) return
        shown = rate
        shownAt = at
        refreshFace()
    }

    private fun refreshFace() =
        ComplicationDataSourceUpdateRequester.create(
                this,
                ComponentName(this, StrapSource::class.java),
            )
            .requestUpdateAll()

    override fun onDestroy() {
        if (running) {
            running = false
            unregisterReceiver(screen)
            refreshFace()
            val context = applicationContext
            WearApp.scope.launch {
                heart.end()?.let { Library.of(context).addToMinutes(listOf(it)) }
                // Until the next time it is switched on.
                StrapFinder.update(context)
            }
        }
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION = 4
        private const val WAIT_MS = 3 * 60_000L

        @Volatile
        var running = false
            private set

        /** False when the system doesn't allow it at this moment. */
        fun start(context: Context): Boolean {
            if (running) return true
            try {
                context.startForegroundService(Intent(context, StrapService::class.java))
                return true
            } catch (e: IllegalStateException) {
                Log.i("Kinora", "strap service not allowed yet")
                return false
            }
        }
    }
}
