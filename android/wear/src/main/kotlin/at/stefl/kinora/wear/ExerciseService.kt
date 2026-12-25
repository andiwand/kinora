package at.stefl.kinora.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener2
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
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
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAccuracy
import androidx.health.services.client.data.LocationData
import androidx.health.services.client.endExercise
import androidx.health.services.client.flush
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.getCurrentExerciseInfo
import androidx.health.services.client.pauseExercise
import androidx.health.services.client.resumeExercise
import androidx.health.services.client.startExercise
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Source
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Stream
import at.stefl.kinora.core.writeWorkout
import at.stefl.kinora.shared.Announcer
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Recorder
import at.stefl.kinora.shared.StrapEvent
import at.stefl.kinora.shared.StrapLink
import at.stefl.kinora.shared.Sync
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.workoutOf
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Records a workout on the watch. The sensors come from Health Services, which saves battery while
 * the screen is off. When it refuses, or another app takes it over, the plain sensors go on.
 */
class ExerciseService : LifecycleService(), SensorEventListener2, LocationListener {
    private val context: Context = this
    private val client by lazy { HealthServices.getClient(this).exerciseClient }
    private var recorder: Recorder? = null
    private var announcer: Announcer? = null
    private var guideLock: PowerManager.WakeLock? = null
    private var buzz: Boolean? = null
    private var voice: Boolean? = null
    private var lock: PowerManager.WakeLock? = null
    private var lastPressure = 0L
    private var steps = 0L
    private var plain = false
    private var outdoors = false
    private var starting: Job? = null
    /** From here on the end of the exercise is wanted, and no reason to go on in another way. */
    private var ending = false
    /** Health Services was told about a pause. */
    private var held = false
    private val ended = CompletableDeferred<Unit>()
    private var counterStart: Long? = null
    private var emptied = CompletableDeferred<Unit>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (recorder != null || starting != null) return START_STICKY
        // Without an intent the system brings the service back after a crash.
        val sport = intent?.getStringExtra(SPORT)?.let(Sport::valueOf)
        val library = Library.of(this)
        val cut = if (sport == null) library.interrupted() else null
        if (sport == null && cut == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        outdoors = sport != Sport.STRENGTH && may(Manifest.permission.ACCESS_FINE_LOCATION)
        // Without any permission it still keeps the time, the laps and the sets.
        val types =
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or
                (if (outdoors) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        val started = cut?.started ?: SystemClock.elapsedRealtime()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(sport, started), types)
        } catch (e: SecurityException) {
            return cutOff(e)
        } catch (e: IllegalStateException) {
            return cutOff(e)
        }
        if (intent?.hasExtra(BUZZ) == true) {
            buzz = intent.getBooleanExtra(BUZZ, true)
            voice = intent.getBooleanExtra(VOICE, false)
        }
        val planned = intent?.getStringExtra(PLANNED)?.let(::workoutOf)
        val fresh =
            try {
                if (cut == null) Recorder.start(library, sport!!, Source.WATCH, planned) else null
            } catch (e: IOException) {
                Log.w("Kinora", "starting", e)
                Toast.makeText(this, R.string.storage_full_start, Toast.LENGTH_LONG).show()
                stopSelf()
                return START_NOT_STICKY
            }
        if (fresh != null) begin(fresh)
        starting = lifecycleScope.launch {
            val recorder = fresh ?: Recorder.resume(library, cut!!)
            if (recorder == null) {
                stopSelf()
                return@launch
            }
            if (fresh == null) {
                outdoors = outdoors && recorder.info.sport != Sport.STRENGTH
                begin(recorder)
            }
            startExercise(recorder.info.sport)
            // Pauses save battery: the GPS rests too.
            recorder.live
                .map { it.paused }
                .distinctUntilChanged()
                .collect { if (it) pauseExercise() else resumeExercise() }
        }
        return START_STICKY
    }

    /** The system doesn't let us go on from the background. Opening the app does. */
    private fun cutOff(e: Exception): Int {
        Log.w("Kinora", "going on", e)
        if (may(Manifest.permission.POST_NOTIFICATIONS))
            getSystemService(NotificationManager::class.java)
                .notify(
                    CUT_OFF,
                    NotificationCompat.Builder(this, CHANNEL_NOTICED)
                        .setSmallIcon(R.drawable.ic_launcher_monochrome)
                        .setContentTitle(context.getString(R.string.cut_off))
                        .setContentText(context.getString(R.string.cut_off_hint))
                        .setContentIntent(Sources.open(this))
                        .setAutoCancel(true)
                        .build(),
                )
        stopSelf()
        return START_NOT_STICKY
    }

    private fun begin(recorder: Recorder) {
        this.recorder = recorder
        active.value = recorder
        getSystemService(NotificationManager::class.java).cancel(CUT_OFF)
        // One that was cut off before and not gone on with is a workout of its own.
        lifecycleScope.launch { Library.of(context).adopt() }
        listen(recorder)
        lifecycleScope.launch { recorder.learnWeight() }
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

    private suspend fun pauseExercise() {
        if (plain) return restPlainly()
        try {
            client.pauseExercise()
            held = true
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "pause", e)
        }
    }

    private suspend fun resumeExercise() {
        if (plain) return workPlainly()
        if (!held) return
        held = false
        try {
            client.resumeExercise()
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "resume", e)
        }
    }

    // The status is public in the documentation, but lint takes its companion for internal.
    @SuppressLint("RestrictedApi")
    private suspend fun startExercise(sport: Sport) {
        try {
            val known = client.getCapabilities()
            val type =
                sport.exercise.takeIf { it in known.supportedExerciseTypes } ?: ExerciseType.WORKOUT
            val able = known.getExerciseTypeCapabilities(type)
            // Wakes the watch at each kilometre, or the buzz would come with the next bundle.
            val kilometres =
                sport.onFoot &&
                    outdoors &&
                    may(Manifest.permission.ACTIVITY_RECOGNITION) &&
                    DataType.DISTANCE_TOTAL in able.supportedDataTypes &&
                    ComparisonType.GREATER_THAN_OR_EQUAL in
                        able.supportedGoals[DataType.DISTANCE_TOTAL].orEmpty()
            val wanted =
                buildSet<DataType<*, *>> {
                    if (kilometres) add(DataType.DISTANCE_TOTAL)
                    if (may(PERMISSION_HEART)) add(DataType.HEART_RATE_BPM)
                    if (may(Manifest.permission.ACTIVITY_RECOGNITION)) {
                        add(DataType.STEPS)
                        // Not every watch knows them.
                        if (sport == Sport.RUN) {
                            add(DataType.GROUND_CONTACT_TIME)
                            add(DataType.VERTICAL_OSCILLATION)
                        }
                    }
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
            // After a crash of the app the exercise itself is still running.
            if (
                client.getCurrentExerciseInfo().exerciseTrackedStatus !=
                    ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
            )
                client.startExercise(config.build())
            // It may have been cut off in a pause.
            else held = true
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "Health Services", e)
            listenPlainly()
        } catch (e: SecurityException) {
            // A permission was refused. What the others allow is still recorded.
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
                        val before = recorder?.live?.value?.splits?.size
                        // Our own distance may need a moment more to reach the kilometre.
                        repeat(4) {
                            if (recorder?.live?.value?.splits?.size != before) return@launch
                            fresh()
                            delay(3000)
                        }
                    }
                if (update.exerciseStateInfo.state.isEnded) {
                    ended.complete(Unit)
                    listenPlainly()
                }
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) = Unit
        }

    /** Asks for what the sensors still hold back to save battery. */
    private suspend fun fresh() {
        getSystemService(SensorManager::class.java).flush(this)
        if (plain) return
        try {
            client.flush()
        } catch (e: HealthServicesException) {
            Log.w("Kinora", "flush", e)
        }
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
        for (p in data.getData(DataType.GROUND_CONTACT_TIME)) recorder.form(
            Stream.CONTACT,
            p.value.toDouble(),
            p.timeDurationFromBoot.toMillis(),
        )
        // Centimetres.
        for (p in data.getData(DataType.VERTICAL_OSCILLATION)) recorder.form(
            Stream.BOUNCE,
            p.value / 100,
            p.timeDurationFromBoot.toMillis(),
        )
        for (p in data.getData(DataType.STEPS)) {
            // The first number is where the counting starts.
            if (steps == 0L) recorder.steps(0, p.startDurationFromBoot.toMillis())
            steps += p.value
            recorder.steps(steps, p.endDurationFromBoot.toMillis())
        }
        recorder.flush()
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
        // One that wakes the watch before its memory is full, or values are lost while it sleeps.
        val pressure =
            sensors.getDefaultSensor(Sensor.TYPE_PRESSURE, true)
                ?: sensors.getDefaultSensor(Sensor.TYPE_PRESSURE)
        if (pressure != null) {
            // Rare bundles let the watch sleep in between. Some room is left in the memory.
            val room =
                pressure.fifoReservedEventCount.takeIf { it > 0 } ?: pressure.fifoMaxEventCount
            val seconds = (room * 2 / 3).coerceIn(10, 300)
            sensors.registerListener(this, pressure, 1_000_000, seconds * 1_000_000)
        }
        val settings = Library.of(this).settings.data.value
        if (settings.strapAddress != null) {
            lifecycleScope.launch {
                StrapLink.forWorkout(context).collect {
                    if (it is StrapEvent.Beat && it.beat.contact)
                        recorder.heartRate(it.beat.heartRate, Source.STRAP, it.beat.intervalsMs)
                }
            }
            lifecycleScope.launch { StrapFace.follow(applicationContext) }
        }
        // After a crash the choice for this workout is lost, and the usual one counts.
        val announcer = Announcer(this, buzz ?: settings.splitBuzz, voice ?: settings.splitVoice)
        this.announcer = announcer
        lifecycleScope.launch { announcer.follow(recorder) }
        if (recorder.live.value.plan != null) guide(recorder)
    }

    /**
     * An interval ends at a certain metre, so with a plan the watch stays awake and asks for its
     * values all the time. It costs battery, and a cue half a minute late would be worth nothing.
     */
    private fun guide(recorder: Recorder) {
        guideLock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinora:guide")
                .apply { acquire(LONGEST_MS) }
        lifecycleScope.launch {
            while (recorder.live.value.let { it.progress(it.activeMs()) } != null) {
                fresh()
                delay(4000)
            }
            guideLock?.takeIf { it.isHeld }?.release()
        }
    }

    /**
     * Goes on without Health Services. Needs the processor all the time, so it is second choice.
     */
    private fun listenPlainly() {
        val recorder = recorder ?: return
        if (plain || ending) return
        plain = true
        // Costs next to nothing, so it goes on in a pause.
        if (may(Manifest.permission.ACTIVITY_RECOGNITION)) listenTo(Sensor.TYPE_STEP_COUNTER)
        // The system ends an exercise that is paused for long.
        if (!recorder.live.value.paused) workPlainly()
    }

    @SuppressLint("MissingPermission")
    private fun workPlainly() {
        if (ending || lock?.isHeld == true) return
        lock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kinora:recording")
                .apply { acquire(LONGEST_MS) }
        if (outdoors)
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0f, mainExecutor, this)
        if (may(PERMISSION_HEART)) listenTo(Sensor.TYPE_HEART_RATE)
    }

    /** A pause saves battery: only the button wakes the watch again. */
    private fun restPlainly() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.let {
            sensors.unregisterListener(this, it)
        }
        lock?.takeIf { it.isHeld }?.release()
    }

    private fun listenTo(type: Int) {
        val sensors = getSystemService(SensorManager::class.java)
        sensors.getDefaultSensor(type)?.let {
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
            Sensor.TYPE_STEP_COUNTER -> {
                // This counter began somewhere else. Go on from what Health Services counted.
                val total = event.values[0].toLong()
                val start = counterStart ?: total.also { counterStart = it }
                recorder?.steps(steps + total - start, at)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onFlushCompleted(sensor: Sensor?) {
        emptied.complete(Unit)
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        getSystemService(SensorManager::class.java).unregisterListener(this)
        lock?.takeIf { it.isHeld }?.release()
        guideLock?.takeIf { it.isHeld }?.release()
        announcer?.close()
        active.value = null
        super.onDestroy()
    }

    /** Gets what Health Services still holds, then lets go of it, even when a step fails. */
    private suspend fun release() {
        ending = true
        starting?.cancelAndJoin()
        emptied = CompletableDeferred()
        // The last minutes of height are still in the barometer.
        if (getSystemService(SensorManager::class.java).flush(this))
            withTimeoutOrNull(1500) { emptied.await() }
        // Another app or the system ended it already, or it never began.
        if (plain) return
        suspend fun attempt(what: String, block: suspend () -> Unit) {
            try {
                block()
            } catch (e: HealthServicesException) {
                Log.w("Kinora", what, e)
            } catch (e: SecurityException) {
                Log.w("Kinora", what, e)
            }
        }
        attempt("flush") { client.flush() }
        attempt("end") {
            client.endExercise()
            // The last values come before this state.
            withTimeoutOrNull(3000) { ended.await() }
        }
        attempt("callback") { client.clearUpdateCallback(callback) }
    }

    private fun notification(sport: Sport?, started: Long): android.app.Notification {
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
                .setContentTitle(getString(sport?.label ?: R.string.app_name))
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
                    .addPart("time", Status.StopwatchPart(started))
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
        private const val PLANNED = "planned"
        private const val BUZZ = "buzz"
        private const val VOICE = "voice"
        private const val NOTIFICATION = 1
        private const val CUT_OFF = 3
        private const val LONGEST_MS = 24 * 3_600_000L
        private val active = MutableStateFlow<Recorder?>(null)
        val current: StateFlow<Recorder?> = active

        // The service runs in the process of the app, so the app may talk to it directly.
        @SuppressLint("StaticFieldLeak") private var running: ExerciseService? = null

        fun start(
            context: Context,
            sport: Sport,
            planned: PlannedWorkout? = null,
            buzz: Boolean = Library.of(context).settings.data.value.splitBuzz,
            voice: Boolean = Library.of(context).settings.data.value.splitVoice,
        ) {
            context.startForegroundService(
                Intent(context, ExerciseService::class.java)
                    .putExtra(SPORT, sport.name)
                    .putExtra(PLANNED, planned?.let(::writeWorkout))
                    .putExtra(BUZZ, buzz)
                    .putExtra(VOICE, voice)
            )
        }

        /** Goes on with a workout that a crash cut off a moment ago. */
        fun goOn(context: Context) {
            if (active.value == null && Library.of(context).interrupted() != null)
                context.startForegroundService(Intent(context, ExerciseService::class.java))
        }

        /** Somebody looks at the screen. */
        suspend fun refresh() {
            running?.takeIf { active.value != null && !it.ending }?.fresh()
        }

        /** Ends the workout and returns it, or null when it was thrown away. */
        suspend fun stop(context: Context, keep: Boolean): String? {
            val recorder = current.value ?: return null
            // In the scope of the app: leaving the screen must not stop it half-way.
            return WearApp.scope
                .async {
                    try {
                        running?.let { withContext(Dispatchers.Main) { it.release() } }
                        if (keep) recorder.finish()
                        else {
                            recorder.discard()
                            null
                        }
                    } finally {
                        running = null
                        context.stopService(Intent(context, ExerciseService::class.java))
                        if (keep)
                            WearApp.scope.launch {
                                Sync(context.applicationContext).sendRecordings()
                            }
                    }
                }
                .await()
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
