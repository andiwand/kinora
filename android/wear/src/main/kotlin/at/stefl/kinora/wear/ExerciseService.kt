package at.stefl.kinora.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.HealthServicesException
import androidx.health.services.client.clearUpdateCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.ComparisonType
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeCondition
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseGoal
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationData
import androidx.health.services.client.endExercise
import androidx.health.services.client.flush
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.startExercise
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Recorder
import at.stefl.kinora.shared.StrapEvent
import at.stefl.kinora.shared.Straps
import at.stefl.kinora.shared.Sync
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.mayUseBluetooth
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Records a workout on the watch. The sensors come from Health Services, which saves battery while
 * the screen is off. When it refuses, or another app takes it over, the plain sensors go on.
 */
class ExerciseService : LifecycleService(), SensorEventListener, LocationListener {
    private val context: Context = this
    private val client by lazy { HealthServices.getClient(this).exerciseClient }
    private var recorder: Recorder? = null
    private var lock: PowerManager.WakeLock? = null
    private var lastPressure = 0L
    private var steps = 0L
    private var plain = false
    private var outdoors = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val sport = intent?.getStringExtra(SPORT)?.let(Sport::valueOf)
        if (sport == null || recorder != null) return START_NOT_STICKY
        outdoors = sport != Sport.STRENGTH && may(Manifest.permission.ACCESS_FINE_LOCATION)
        val health = may(Manifest.permission.ACTIVITY_RECOGNITION) || may(PERMISSION_HEART)
        val types =
            (if (outdoors) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0) or
                (if (health) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0)
        if (types == 0) {
            // Without any permission there is nothing to record. The app asks for them first.
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(this, NOTIFICATION, notification(sport), types)
        val recorder = Recorder(Library.of(this), sport, Source.WATCH)
        this.recorder = recorder
        active.value = recorder
        lifecycleScope.launch { startExercise(sport) }
        listen(recorder)
        return START_NOT_STICKY
    }

    private suspend fun startExercise(sport: Sport) {
        try {
            val type = sport.exercise
            val able = client.getCapabilities().getExerciseTypeCapabilities(type)
            // Wakes the watch at each kilometre, or the buzz would come with the next bundle.
            val kilometres =
                sport.onFoot &&
                    outdoors &&
                    DataType.DISTANCE_TOTAL in able.supportedDataTypes &&
                    ComparisonType.GREATER_THAN_OR_EQUAL in
                        able.supportedGoals[DataType.DISTANCE_TOTAL].orEmpty()
            val wanted =
                buildSet<DataType<*, *>> {
                    if (kilometres) add(DataType.DISTANCE_TOTAL)
                    if (may(PERMISSION_HEART)) add(DataType.HEART_RATE_BPM)
                    if (may(Manifest.permission.ACTIVITY_RECOGNITION)) add(DataType.STEPS)
                    if (outdoors) add(DataType.LOCATION)
                }
            val config =
                ExerciseConfig.builder(type)
                    .setDataTypes(wanted.filter { it in able.supportedDataTypes }.toSet())
                    .setIsAutoPauseAndResumeEnabled(false)
                    .setIsGpsEnabled(outdoors)
            if (kilometres)
                config.setExerciseGoals(
                    listOf(
                        ExerciseGoal.createMilestone(
                            DataTypeCondition(
                                DataType.DISTANCE_TOTAL,
                                1000.0,
                                ComparisonType.GREATER_THAN_OR_EQUAL,
                            ),
                            1000.0,
                        )
                    )
                )
            client.setUpdateCallback(callback)
            client.startExercise(config.build())
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "Health Services", e)
            listenPlainly()
        }
    }

    private val callback =
        object : ExerciseUpdateCallback {
            override fun onRegistered() = Unit

            override fun onRegistrationFailed(throwable: Throwable) = listenPlainly()

            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                take(update.latestMetrics)
                if (update.latestAchievedGoals.isNotEmpty())
                    lifecycleScope.launch {
                        try {
                            client.flush()
                        } catch (e: HealthServicesException) {
                            Log.w("Kinora", "flush", e)
                        }
                    }
                if (update.exerciseStateInfo.state.isEnded) listenPlainly()
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) = Unit
        }

    private fun take(data: DataPointContainer) {
        val recorder = recorder ?: return
        for (p in data.getData(DataType.LOCATION)) recorder.location(
            p.value.toLocation(
                p.timeDurationFromBoot.toNanos(),
                (p.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters,
            )
        )
        for (p in data.getData(DataType.HEART_RATE_BPM)) recorder.heartRate(
            p.value.roundToInt(),
            Source.WATCH,
            at = p.timeDurationFromBoot.toMillis(),
        )
        for (p in data.getData(DataType.STEPS)) {
            // The first number is where the counting starts.
            if (steps == 0L) recorder.steps(0, p.startDurationFromBoot.toMillis())
            steps += p.value
            recorder.steps(steps, p.endDurationFromBoot.toMillis())
        }
    }

    private fun LocationData.toLocation(nanos: Long, accuracy: Double?) =
        Location(LocationManager.GPS_PROVIDER).also {
            it.latitude = latitude
            it.longitude = longitude
            it.elapsedRealtimeNanos = nanos
            // The library marks an unknown height with an impossible number.
            if (altitude in -500.0..10_000.0) it.altitude = altitude
            if (accuracy != null && accuracy < 10_000) it.accuracy = accuracy.toFloat()
        }

    private fun listen(recorder: Recorder) {
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL, 10_000_000)
        }
        val settings = Library.of(this).settings.data.value
        val strap = settings.strapAddress
        if (strap != null && mayUseBluetooth())
            lifecycleScope.launch {
                Straps(context).beats(strap).collect {
                    if (it is StrapEvent.Beat && it.beat.contact)
                        recorder.heartRate(it.beat.heartRate, Source.STRAP, it.beat.intervalsMs)
                }
            }
        lifecycleScope.launch {
            recorder.live
                .map { it.split }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { if (settings.splitBuzz) buzz(0, 300, 150, 300) }
        }
    }

    private fun buzz(vararg pattern: Long) =
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(pattern, -1))

    /**
     * Goes on without Health Services. Needs the processor all the time, so it is second choice.
     */
    @SuppressLint("MissingPermission")
    private fun listenPlainly() {
        if (plain || recorder == null) return
        plain = true
        lock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinora:recording")
                .apply { acquire(LONGEST_MS) }
        if (outdoors)
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0f, mainExecutor, this)
        val sensors = getSystemService(SensorManager::class.java)
        val types = buildList {
            if (may(PERMISSION_HEART)) add(Sensor.TYPE_HEART_RATE)
            // Two counters with different starts don't mix.
            if (may(Manifest.permission.ACTIVITY_RECOGNITION) && steps == 0L)
                add(Sensor.TYPE_STEP_COUNTER)
        }
        for (type in types) sensors.getDefaultSensor(type)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onLocationChanged(location: Location) {
        recorder?.location(location)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val at = event.timestamp / 1_000_000
        when (event.sensor.type) {
            Sensor.TYPE_PRESSURE -> {
                // Once a second is plenty.
                if (event.timestamp - lastPressure < 1_000_000_000) return
                lastPressure = event.timestamp
                recorder?.pressure(event.values[0].toDouble(), at)
            }
            Sensor.TYPE_HEART_RATE ->
                if (event.accuracy > SensorManager.SENSOR_STATUS_UNRELIABLE)
                    recorder?.heartRate(event.values[0].roundToInt(), Source.WATCH, at = at)
            Sensor.TYPE_STEP_COUNTER -> recorder?.steps(event.values[0].toLong(), at)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        getSystemService(SensorManager::class.java).unregisterListener(this)
        lock?.takeIf { it.isHeld }?.release()
        active.value = null
        super.onDestroy()
    }

    /** Gets what Health Services still holds, then lets go of it. */
    private suspend fun release() {
        if (plain) return
        try {
            client.flush()
            client.endExercise()
            client.clearUpdateCallback(callback)
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "end", e)
        }
    }

    private fun notification(sport: Sport): android.app.Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val builder =
            NotificationCompat.Builder(this, CHANNEL_RECORDING)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(getString(sport.label))
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setOngoing(true)
                .setContentIntent(open)
        // Brings the watch face a symbol that leads back here.
        OngoingActivity.Builder(this, NOTIFICATION, builder)
            .setStaticIcon(R.drawable.ic_launcher_monochrome)
            .setTouchIntent(open)
            .setStatus(
                Status.Builder()
                    .addTemplate("#time#")
                    .addPart("time", Status.StopwatchPart(SystemClock.elapsedRealtime()))
                    .build()
            )
            .build()
            .apply(this)
        return builder.build()
    }

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    companion object {
        private const val SPORT = "sport"
        private const val NOTIFICATION = 1
        private const val LONGEST_MS = 24 * 3_600_000L
        private val active = MutableStateFlow<Recorder?>(null)
        val current: StateFlow<Recorder?> = active

        // The service runs in the process of the app, so the app may talk to it directly.
        @SuppressLint("StaticFieldLeak") private var running: ExerciseService? = null

        fun start(context: Context, sport: Sport) {
            context.startForegroundService(
                Intent(context, ExerciseService::class.java).putExtra(SPORT, sport.name)
            )
        }

        /** Ends the workout and returns it, or null when it was thrown away. */
        suspend fun stop(context: Context, keep: Boolean): String? {
            val recorder = current.value ?: return null
            running?.release()
            running = null
            val workout = if (keep) recorder.finish() else null
            if (!keep) recorder.discard()
            context.stopService(Intent(context, ExerciseService::class.java))
            if (keep) WearApp.scope.launch { Sync(context.applicationContext).sendRecordings() }
            return workout
        }
    }
}

private val Sport.exercise: ExerciseType
    get() =
        when (this) {
            Sport.RUN -> ExerciseType.RUNNING
            Sport.WALK -> ExerciseType.WALKING
            Sport.HIKE -> ExerciseType.HIKING
            Sport.RIDE -> ExerciseType.BIKING
            Sport.STRENGTH -> ExerciseType.STRENGTH_TRAINING
            Sport.OTHER -> ExerciseType.WORKOUT
        }
