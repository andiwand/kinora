package at.stefl.kinora

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import androidx.core.util.isNotEmpty
import at.stefl.kinora.core.Profile
import at.stefl.kinora.core.Renpho
import at.stefl.kinora.core.ScaleReading
import at.stefl.kinora.shared.NOTIFICATIONS
import at.stefl.kinora.shared.bluetoothOn
import at.stefl.kinora.shared.mayUseBluetooth
import at.stefl.kinora.shared.shortUuid
import java.time.LocalDate
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

sealed interface ScaleEvent {
    data class Found(val address: String, val name: String) : ScaleEvent

    data class Weight(val reading: ScaleReading) : ScaleEvent
}

/**
 * Reads a RENPHO scale over Bluetooth, without its app or its cloud. The scale is only awake while
 * somebody stands on it, so the search runs until it appears. The protocols are in spec/scale.md.
 */
@SuppressLint("MissingPermission")
class Scale(private val context: Context, private val profile: Profile) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null

    /** Looks for a scale, or for the one with [known], and reads it until the flow is cancelled. */
    fun weigh(known: String?): Flow<ScaleEvent> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || !context.mayUseBluetooth()) {
            close()
            return@callbackFlow
        }
        val callback =
            object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val device = result.device
                    if (known != null && device.address != known) return
                    val data = result.scanRecord?.manufacturerSpecificData
                    val company = if (data != null && data.isNotEmpty()) data.keyAt(0) else null
                    val bytes = if (data != null && data.isNotEmpty()) data.valueAt(0) else null
                    val name = result.scanRecord?.deviceName ?: device.name
                    val address =
                        device.address.split(':').map { it.toInt(16).toByte() }.toByteArray()
                    if (!Renpho.isScale(name, company, bytes, address)) return
                    trySend(ScaleEvent.Found(device.address, name ?: "RENPHO"))
                    // Some only shout the weight and don't accept a connection.
                    val shouted =
                        if (company != null && bytes != null) Renpho.parseBroadcast(company, bytes)
                        else null
                    if (shouted != null) trySend(ScaleEvent.Weight(shouted))
                    else if (gatt == null && !isBroadcaster(bytes))
                        connect(device, this@callbackFlow)
                }
            }
        scanner.startScan(
            null,
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
            callback,
        )
        awaitClose {
            if (context.bluetoothOn()) scanner.stopScan(callback)
            gatt?.close()
            gatt = null
        }
    }

    private fun isBroadcaster(data: ByteArray?) =
        data != null && data.size > 1 && data[0] == 0xAA.toByte() && data[1] == 0xBB.toByte()

    private fun connect(device: BluetoothDevice, out: ProducerScope<ScaleEvent>) {
        gatt = device.connectGatt(context, false, Conversation(out), BluetoothDevice.TRANSPORT_LE)
    }

    private inner class Conversation(private val out: ProducerScope<ScaleEvent>) :
        BluetoothGattCallback() {
        // Android does one thing at a time; the rest waits here.
        private val waiting = ArrayDeque<(BluetoothGatt) -> Boolean>()
        private var busy = false

        private fun next(gatt: BluetoothGatt, then: ((BluetoothGatt) -> Boolean)? = null) =
            synchronized(waiting) {
                if (then != null) waiting += then else busy = false
                while (!busy) busy = (waiting.removeFirstOrNull() ?: break)(gatt)
            }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) gatt.discoverServices()
            else {
                gatt.close()
                // It sleeps again. The search goes on for the next time.
                if (this@Scale.gatt === gatt) this@Scale.gatt = null
            }
        }

        private fun find(gatt: BluetoothGatt, id: Int): BluetoothGattCharacteristic? =
            gatt.services.firstNotNullOfOrNull { it.getCharacteristic(shortUuid(id)) }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            for (id in
                listOf(
                    Renpho.QN_NOTIFY,
                    Renpho.QN2_NOTIFY,
                    Renpho.QN2_INDICATE,
                    Renpho.LEFU_NOTIFY,
                )) {
                val characteristic = find(gatt, id) ?: continue
                val value =
                    if (id == Renpho.QN2_INDICATE) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                next(gatt) {
                    it.setCharacteristicNotification(characteristic, true)
                    val descriptor = characteristic.getDescriptor(NOTIFICATIONS)
                    descriptor != null &&
                        it.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
                }
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            d: BluetoothGattDescriptor,
            status: Int,
        ) = next(gatt)

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            c: BluetoothGattCharacteristic,
            status: Int,
        ) = next(gatt)

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == shortUuid(Renpho.LEFU_NOTIFY)) {
                Renpho.parseLefu(value)?.let { out.trySend(ScaleEvent.Weight(it)) }
                return
            }
            when (
                val message =
                    Renpho.parseQn(value, profile, System.currentTimeMillis(), LocalDate.now().year)
            ) {
                is Renpho.Message.Weight -> out.trySend(ScaleEvent.Weight(message.reading))
                is Renpho.Message.Reply -> {
                    val target =
                        find(gatt, Renpho.QN_WRITE)
                            ?: (if (message.time) find(gatt, Renpho.QN2_WRITE_TIME) else null)
                            ?: find(gatt, Renpho.QN2_WRITE)
                            ?: return
                    val type =
                        if (target.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
                            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    next(gatt) {
                        it.writeCharacteristic(target, message.bytes, type) ==
                            BluetoothStatusCodes.SUCCESS
                    }
                }
                null -> {}
            }
        }
    }
}
