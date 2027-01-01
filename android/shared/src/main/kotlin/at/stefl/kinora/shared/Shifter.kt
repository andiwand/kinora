package at.stefl.kinora.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import at.stefl.kinora.core.Di2
import at.stefl.kinora.core.Gears
import at.stefl.kinora.core.WirelessShifter
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withTimeoutOrNull

/** How the shifting is doing. The gear is only known after the first shift. */
data class ShifterNow(
    val connected: Boolean = false,
    val gears: Gears? = null,
    val battery: Int? = null,
    /** Those with a coin cell. Empty when the bike doesn't tell. */
    val shifters: List<WirelessShifter> = emptyList(),
    /** It is something else, for example a power meter of the same maker. */
    val wrong: Boolean = false,
)

private val SHIFTING = UUID.fromString(Di2.uuid(Di2.SERVICE))
private val GEARS = UUID.fromString(Di2.uuid(Di2.GEARS))

/**
 * The electronic shifting of the bike, a Shimano Di2. Kinora only listens: it writes nothing but
 * the wish to be told. Callers check [mayUseBluetooth] first.
 */
@SuppressLint("MissingPermission")
class Shifters(private val context: Context) {
    /** Those that are awake and near. */
    fun nearby(): Flow<Nearby> =
        context.nearby(
            listOf(SHIFTING, UUID.fromString(Di2.uuid(Di2.SERVICE_SETTINGS))),
            unnamed = "Shimano",
        )

    /** Follows one of them, and comes back by itself after it slept or was away. */
    fun follow(address: String): Flow<ShifterNow> = channelFlow {
        val device =
            context
                .getSystemService(BluetoothManager::class.java)
                ?.adapter
                ?.getRemoteDevice(address) ?: return@channelFlow
        // The first try is quick, and the later ones wait until it wakes up.
        var patient = false
        var wrong = false
        while (!wrong) {
            if (!context.mayUseBluetooth() || !context.bluetoothOn()) {
                delay(AGAIN_MS)
                continue
            }
            val over = CompletableDeferred<Boolean>()
            val gatt =
                device.connectGatt(
                    context,
                    patient,
                    Listener({ trySend(it) }, over),
                    BluetoothDevice.TRANSPORT_LE,
                )
            try {
                // Switching Bluetooth off ends the connection without a word.
                while (!over.isCompleted && context.bluetoothOn()) withTimeoutOrNull(AGAIN_MS) {
                    over.await()
                }
                wrong = over.isCompleted && over.await()
            } finally {
                gatt?.close()
            }
            send(ShifterNow(wrong = wrong))
            patient = true
            delay(AGAIN_MS)
        }
    }

    /** Ends [over] with true when this is no shifting at all. */
    private class Listener(
        private val tell: (ShifterNow) -> Unit,
        private val over: CompletableDeferred<Boolean>,
    ) : BluetoothGattCallback() {
        private var now = ShifterNow(connected = true)
        // Bluetooth does one thing at a time.
        private val steps = ArrayDeque<(BluetoothGatt) -> Boolean>()

        private fun next(gatt: BluetoothGatt) {
            while (steps.isNotEmpty()) if (steps.removeFirst()(gatt)) return
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) gatt.discoverServices()
            else if (newState == BluetoothProfile.STATE_DISCONNECTED) over.complete(false)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                over.complete(false)
                return
            }
            val gears = gatt.getService(SHIFTING)?.getCharacteristic(GEARS)
            if (gears == null) {
                over.complete(true)
                return
            }
            tell(now)
            val battery = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY)
            steps += { it.listenTo(gears) }
            if (gears.can(BluetoothGattCharacteristic.PROPERTY_READ))
                steps += { it.readCharacteristic(gears) }
            if (battery != null) {
                steps += { it.readCharacteristic(battery) }
                if (battery.can(BluetoothGattCharacteristic.PROPERTY_NOTIFY))
                    steps += { it.listenTo(battery) }
            }
            next(gatt)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, d: BluetoothGattDescriptor, s: Int) =
            next(gatt)

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) heard(characteristic.uuid, value)
            next(gatt)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) = heard(characteristic.uuid, value)

        private fun heard(from: UUID, value: ByteArray) {
            val before = now
            when (from) {
                GEARS -> {
                    Di2.parse(value)?.let { now = now.copy(gears = it) }
                    Di2.parseShifters(value)?.let { now = now.copy(shifters = it) }
                }
                BATTERY ->
                    value
                        .firstOrNull()
                        ?.toInt()
                        ?.takeIf { it in 0..100 }
                        ?.let { now = now.copy(battery = it) }
            }
            if (now != before) tell(now)
        }
    }

    private companion object {
        const val AGAIN_MS = 3000L
    }
}

private fun BluetoothGattCharacteristic.can(property: Int) = properties and property != 0

@SuppressLint("MissingPermission")
private fun BluetoothGatt.listenTo(characteristic: BluetoothGattCharacteristic): Boolean {
    setCharacteristicNotification(characteristic, true)
    val descriptor = characteristic.getDescriptor(NOTIFICATIONS) ?: return false
    return writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
        BluetoothStatusCodes.SUCCESS
}

/**
 * The one connection to the shifting of the user, shared by the screens and the workout. It is open
 * while somebody collects [now].
 */
@OptIn(ExperimentalCoroutinesApi::class)
object ShifterLink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var shared: SharedFlow<ShifterNow>? = null

    fun now(context: Context): Flow<ShifterNow> =
        shared
            ?: synchronized(this) {
                shared ?: open(context.applicationContext).also { shared = it }
            }

    private fun open(context: Context) =
        Settings.of(context)
            .data
            .map { it.shifterAddress }
            .distinctUntilChanged()
            .flatMapLatest {
                if (it == null) flowOf(ShifterNow()) else Shifters(context).follow(it)
            }
            // Whoever joins later must know the gear, too. Going from page to page doesn't cut it.
            .shareIn(scope, SharingStarted.WhileSubscribed(3000, 0), replay = 1)
}
