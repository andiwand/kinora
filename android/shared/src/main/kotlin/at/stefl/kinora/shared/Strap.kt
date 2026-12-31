package at.stefl.kinora.shared

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.ParcelUuid
import android.os.SystemClock
import at.stefl.kinora.core.HeartBeat
import at.stefl.kinora.core.parseHeartRate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

fun shortUuid(id: Int): UUID =
    UUID.fromString(String.format(java.util.Locale.ROOT, "%08x-0000-1000-8000-00805f9b34fb", id))

private val HEART_RATE_SERVICE = shortUuid(0x180D)
private val HEART_RATE = shortUuid(0x2A37)
internal val BATTERY_SERVICE = shortUuid(0x180F)
internal val BATTERY = shortUuid(0x2A19)
val NOTIFICATIONS: UUID = shortUuid(0x2902)

fun Context.mayUseBluetooth(): Boolean =
    listOf(
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.BLUETOOTH_CONNECT,
        )
        .all {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }

fun Context.bluetoothOn(): Boolean =
    getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

data class Nearby(val address: String, val name: String)

/**
 * What is switched on, near, and has one of [services]. What tells no name is left out, or called
 * [unnamed]. Callers check [mayUseBluetooth] first.
 */
@SuppressLint("MissingPermission")
internal fun Context.nearby(services: List<UUID>, unnamed: String? = null): Flow<Nearby> =
    callbackFlow {
        val scanner = getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        if (scanner == null || !mayUseBluetooth()) {
            close()
            return@callbackFlow
        }
        val callback =
            object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val name =
                        result.scanRecord?.deviceName ?: result.device.name ?: unnamed ?: return
                    trySend(Nearby(result.device.address, name))
                }
            }
        scanner.startScan(
            services.map { ScanFilter.Builder().setServiceUuid(ParcelUuid(it)).build() },
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
            callback,
        )
        awaitClose { if (bluetoothOn()) scanner.stopScan(callback) }
    }

sealed interface StrapEvent {
    data class Connected(val battery: Int?) : StrapEvent

    data object Lost : StrapEvent

    data class Beat(val beat: HeartBeat) : StrapEvent
}

/**
 * Heart rate straps and armbands over the standard Bluetooth service, the Polar Verity Sense among
 * them. Callers check [mayUseBluetooth] first.
 */
@SuppressLint("MissingPermission")
class Straps(private val context: Context) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Straps that are switched on and near. */
    fun nearby(): Flow<Nearby> = context.nearby(listOf(HEART_RATE_SERVICE))

    /** The beats of one strap. Comes back by itself when the connection was lost. */
    fun beats(address: String): Flow<StrapEvent> = callbackFlow {
        val device = adapter?.takeIf { context.mayUseBluetooth() }?.getRemoteDevice(address)
        if (device == null) {
            close()
            return@callbackFlow
        }
        // The first try is quick, and gives up after half a minute.
        var gatt: BluetoothGatt? = null
        var again: (() -> Unit)? = null
        // When the connected strap said something, or 0 while it isn't connected.
        val heard = AtomicLong()
        val lost = AtomicBoolean()
        val callback =
            object : BluetoothGattCallback() {
                override fun onConnectionStateChange(
                    gatt: BluetoothGatt,
                    status: Int,
                    newState: Int,
                ) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        heard.set(SystemClock.elapsedRealtime())
                        gatt.discoverServices()
                    } else {
                        heard.set(0)
                        trySend(StrapEvent.Lost)
                        // Only the patient kind waits for a strap that is off or far away.
                        if (again == null) lost.set(true)
                        again?.invoke()
                        again = null
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    val rate =
                        gatt.getService(HEART_RATE_SERVICE)?.getCharacteristic(HEART_RATE) ?: return
                    gatt.setCharacteristicNotification(rate, true)
                    rate.getDescriptor(NOTIFICATIONS)?.let {
                        gatt.writeDescriptor(it, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    }
                }

                // One thing at a time: the battery only after the notifications are on.
                override fun onDescriptorWrite(
                    gatt: BluetoothGatt,
                    d: BluetoothGattDescriptor,
                    status: Int,
                ) {
                    val battery = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY)
                    if (battery == null || !gatt.readCharacteristic(battery))
                        trySend(StrapEvent.Connected(null))
                }

                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    status: Int,
                ) {
                    trySend(StrapEvent.Connected(value.firstOrNull()?.toInt()))
                }

                override fun onCharacteristicChanged(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                ) {
                    heard.set(SystemClock.elapsedRealtime())
                    parseHeartRate(value)?.let { trySend(StrapEvent.Beat(it)) }
                }
            }
        fun connect(patient: Boolean) {
            gatt?.close()
            gatt = device.connectGatt(context, patient, callback, BluetoothDevice.TRANSPORT_LE)
        }
        again = { connect(patient = true) }
        // Switching Bluetooth off ends every connection for good, so a new one is needed after.
        val switch =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                    if (state == BluetoothAdapter.STATE_ON) connect(patient = false)
                    else if (state == BluetoothAdapter.STATE_TURNING_OFF) trySend(StrapEvent.Lost)
                }
            }
        context.registerReceiver(
            switch,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        connect(patient = false)
        // Now and then a connection is there and nothing comes. Then only a new one helps.
        launch {
            while (true) {
                delay(SILENT_MS / 4)
                val last = heard.get()
                val silent = last != 0L && SystemClock.elapsedRealtime() - last >= SILENT_MS
                // The patient kind can fail at once, too.
                if (!lost.getAndSet(false) && !silent) continue
                // It may have come back by itself.
                if (!silent && last != 0L) continue
                heard.set(0)
                again = null
                if (silent) trySend(StrapEvent.Lost)
                connect(patient = true)
            }
        }
        awaitClose {
            again = null
            context.unregisterReceiver(switch)
            gatt?.close()
        }
    }

    private companion object {
        const val SILENT_MS = 60_000L
    }
}
