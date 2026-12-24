package at.stefl.kinora

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Recorder
import at.stefl.kinora.shared.StrapEvent
import at.stefl.kinora.shared.StrapLink
import at.stefl.kinora.shared.Sync
import at.stefl.kinora.shared.label
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

fun Context.mayLocate() =
    checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

/** Records a workout, whether or not the app is on the screen. */
class RecordService : LifecycleService(), SensorEventListener, LocationListener {
    private val context: Context = this
    private var recorder: Recorder? = null
    private var lock: PowerManager.WakeLock? = null
    private var voice: TextToSpeech? = null
    private var lastPressure = 0L
    private var starting = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (recorder != null || starting) return START_STICKY
        // Without an intent the system brings the service back after a crash.
        val sport = intent?.getStringExtra(SPORT)?.let(Sport::valueOf)
        val library = Library.of(this)
        val cut = if (sport == null) library.interrupted() else null
        if (sport == null && cut == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val outdoors = sport != Sport.STRENGTH && mayLocate()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION,
                notification(sport, cut?.started ?: SystemClock.elapsedRealtime()),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or
                    (if (outdoors) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0),
            )
        } catch (e: SecurityException) {
            return cutOff(e)
        } catch (e: IllegalStateException) {
            return cutOff(e)
        }
        if (cut == null) begin(Recorder.start(library, sport!!, Source.PHONE), outdoors)
        else {
            starting = true
            lifecycleScope.launch {
                val recorder = Recorder.resume(library, cut)
                starting = false
                if (recorder == null) stopSelf()
                else begin(recorder, outdoors && recorder.info.sport != Sport.STRENGTH)
            }
        }
        return START_STICKY
    }

    /** The system doesn't let us go on from the background. Opening the app does. */
    private fun cutOff(e: Exception): Int {
        Log.w("Kinora", "going on", e)
        if (
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
            getSystemService(NotificationManager::class.java)
                .notify(
                    CUT_OFF,
                    NotificationCompat.Builder(this, CHANNEL_CUT_OFF)
                        .setSmallIcon(R.drawable.ic_launcher_monochrome)
                        .setContentTitle(context.getString(R.string.cut_off))
                        .setContentText(context.getString(R.string.cut_off_hint))
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setContentIntent(openApp())
                        .setAutoCancel(true)
                        .build(),
                )
        stopSelf()
        return START_NOT_STICKY
    }

    private fun begin(recorder: Recorder, outdoors: Boolean) {
        this.recorder = recorder
        active.value = recorder
        getSystemService(NotificationManager::class.java).cancel(CUT_OFF)
        // One that was cut off before and not gone on with is a workout of its own.
        lifecycleScope.launch { Library.of(context).adopt() }
        lock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinora:recording")
                .apply { acquire(LONGEST_MS) }
        listen(recorder, outdoors)
        lifecycleScope.launch {
            while (true) {
                delay(5000)
                recorder.expire()
            }
        }
        lifecycleScope.launch {
            recorder.live.first { it.failing }
            Toast.makeText(context, R.string.storage_full, Toast.LENGTH_LONG).show()
        }
    }

    // The caller has checked the permission for the location.
    @SuppressLint("MissingPermission")
    private fun listen(recorder: Recorder, outdoors: Boolean) {
        if (outdoors)
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0f, mainExecutor, this)
        val sensors = getSystemService(SensorManager::class.java)
        for (type in listOf(Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_PRESSURE)) sensors
            .getDefaultSensor(type)
            ?.let {
                sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
        val settings = Library.of(this).settings.data.value
        if (settings.strapAddress != null) {
            lifecycleScope.launch { Sync(context).borrowStrap(20_000) }
            lifecycleScope.launch {
                StrapLink.forWorkout(context).collect {
                    if (it is StrapEvent.Beat && it.beat.contact)
                        recorder.heartRate(it.beat.heartRate, Source.STRAP, it.beat.intervalsMs)
                }
            }
        }
        if (settings.splitVoice) voice = TextToSpeech(this) {}
        lifecycleScope.launch {
            recorder.live
                .map { it.split }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { split ->
                    if (settings.splitBuzz)
                        getSystemService(Vibrator::class.java)
                            .vibrate(
                                VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1)
                            )
                    val minutes = split.timeMs / 60_000
                    val seconds = split.timeMs / 1000 % 60
                    voice?.speak(
                        context.resources.getQuantityString(
                            R.plurals.spoken_split,
                            minutes.toInt(),
                            split.number,
                            minutes,
                            seconds,
                        ),
                        TextToSpeech.QUEUE_ADD,
                        null,
                        "split",
                    )
                }
        }
    }

    override fun onLocationChanged(location: Location) {
        recorder?.location(location)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_COUNTER -> recorder?.steps(event.values[0].toLong())
            Sensor.TYPE_PRESSURE -> {
                // Once a second is plenty.
                if (event.timestamp - lastPressure < 1_000_000_000) return
                lastPressure = event.timestamp
                recorder?.pressure(event.values[0].toDouble())
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        getSystemService(SensorManager::class.java).unregisterListener(this)
        voice?.shutdown()
        lock?.takeIf { it.isHeld }?.release()
        active.value = null
        super.onDestroy()
    }

    private fun openApp() =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun notification(sport: Sport?, started: Long) =
        NotificationCompat.Builder(this, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.recording))
            .setContentText(sport?.let { getString(it.label) })
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setOngoing(true)
            .setUsesChronometer(true)
            .setWhen(System.currentTimeMillis() - SystemClock.elapsedRealtime() + started)
            .setContentIntent(openApp())
            .build()

    companion object {
        private const val SPORT = "sport"
        private const val NOTIFICATION = 1
        private const val CUT_OFF = 2
        private const val LONGEST_MS = 24 * 3_600_000L
        private val active = MutableStateFlow<Recorder?>(null)
        val current: StateFlow<Recorder?> = active

        fun start(context: Context, sport: Sport) {
            context.startForegroundService(
                Intent(context, RecordService::class.java).putExtra(SPORT, sport.name)
            )
        }

        /** Goes on with a workout that a crash cut off a moment ago. */
        fun goOn(context: Context) {
            if (active.value == null && Library.of(context).interrupted() != null)
                context.startForegroundService(Intent(context, RecordService::class.java))
        }

        /** Ends the workout and returns it, or null when it was thrown away. */
        suspend fun stop(context: Context, keep: Boolean): String? {
            val recorder = current.value ?: return null
            // In the scope of the app: turning or leaving the screen must not stop it half-way.
            return (context.applicationContext as KinoraApp)
                .scope
                .async {
                    try {
                        if (keep) recorder.finish()
                        else {
                            recorder.discard()
                            null
                        }
                    } finally {
                        context.stopService(Intent(context, RecordService::class.java))
                    }
                }
                .await()
        }
    }
}
