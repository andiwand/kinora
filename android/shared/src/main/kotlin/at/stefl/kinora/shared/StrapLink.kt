package at.stefl.kinora.shared

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update

/** How the strap is doing. The rate is null when it is silent, or not on the skin. */
data class StrapNow(
    val connected: Boolean = false,
    val battery: Int? = null,
    val rate: Int? = null,
)

/**
 * The one connection to the strap of the user, shared by everything on this device that wants it:
 * the workout, the day and the screens. It is open while somebody collects [events].
 */
@OptIn(ExperimentalCoroutinesApi::class)
object StrapLink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** With the time of the last word, because the same rate again is news too. */
    private val state = MutableStateFlow(StrapNow() to 0L)
    private val lentUntil = MutableStateFlow(0L)
    private val holders = MutableStateFlow(0)
    @Volatile private var shared: SharedFlow<StrapEvent>? = null

    /** Only true while somebody collects [events]. */
    val now: StateFlow<StrapNow> =
        state
            .transformLatest { (now, _) ->
                emit(now)
                // What it said last isn't true for ever.
                if (now.rate != null) {
                    delay(SILENT_MS)
                    emit(now.copy(rate = null))
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, StrapNow())

    val lent: Boolean
        get() = SystemClock.elapsedRealtime() < lentUntil.value

    /**
     * Lets the other device have the strap for a while: most talk to one device at a time only. A
     * workout on this device comes first.
     */
    fun lend(lengthMs: Long) {
        lentUntil.value = SystemClock.elapsedRealtime() + lengthMs
    }

    fun events(context: Context): Flow<StrapEvent> =
        shared
            ?: synchronized(this) {
                shared ?: open(context.applicationContext).also { shared = it }
            }

    /** The same for a workout, which keeps the strap even when the other device asks for it. */
    fun forWorkout(context: Context): Flow<StrapEvent> =
        events(context)
            .onStart { holders.update { it + 1 } }
            .onCompletion { holders.update { it - 1 } }

    private fun open(context: Context): SharedFlow<StrapEvent> {
        val away = lentUntil.transformLatest {
            val left = it - SystemClock.elapsedRealtime()
            if (left > 0) {
                emit(true)
                delay(left)
            }
            emit(false)
        }
        return combine(
                Settings.of(context).data.map { it.strapAddress },
                away,
                holders,
            ) { address, away, holders ->
                address.takeIf { !away || holders > 0 }
            }
            .distinctUntilChanged()
            .flatMapLatest { address ->
                if (address == null) flowOf<StrapEvent>(StrapEvent.Lost)
                else
                    flow<StrapEvent> {
                        // The permission may come later.
                        while (!context.mayUseBluetooth()) delay(1000)
                        emitAll(Straps(context).beats(address))
                    }
            }
            .onEach { event ->
                state.update { (now, _) ->
                    when (event) {
                        is StrapEvent.Connected ->
                            now.copy(connected = true, battery = event.battery)
                        is StrapEvent.Beat ->
                            now.copy(
                                connected = true,
                                rate = event.beat.heartRate.takeIf { event.beat.contact },
                            )
                        StrapEvent.Lost -> StrapNow()
                    } to SystemClock.elapsedRealtime()
                }
            }
            .onCompletion { state.value = StrapNow() to 0L }
            // Turning the screen or going from page to page doesn't cut the connection.
            .shareIn(scope, SharingStarted.WhileSubscribed(3000))
    }

    private const val SILENT_MS = 10_000L
}
