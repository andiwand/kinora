package at.stefl.kinora

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.util.Log
import android.view.WindowManager
import at.stefl.kinora.shared.NOTIFICATIONS
import at.stefl.kinora.shared.shortUuid
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Makes an emulator a heart rate strap, for the emulator beside it: they share a made-up Bluetooth.
 * See AGENTS.md. Leaving it switches the strap off.
 */
@SuppressLint("MissingPermission")
class DemoStrapActivity : Activity() {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val listening = mutableSetOf<BluetoothDevice>()
    private var server: BluetoothGattServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.HARDWARE !in setOf("ranchu", "goldfish")) return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val manager = getSystemService(BluetoothManager::class.java)
        val rate =
            BluetoothGattCharacteristic(
                    shortUuid(0x2A37),
                    BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                    0,
                )
                .apply {
                    addDescriptor(
                        BluetoothGattDescriptor(
                            NOTIFICATIONS,
                            BluetoothGattDescriptor.PERMISSION_READ or
                                BluetoothGattDescriptor.PERMISSION_WRITE,
                        )
                    )
                }
        val battery =
            BluetoothGattCharacteristic(
                shortUuid(0x2A19),
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ,
            )
        val answers =
            object : BluetoothGattServerCallback() {
                override fun onConnectionStateChange(device: BluetoothDevice, s: Int, state: Int) {
                    Log.i(TAG, "${device.address} state $state")
                    if (state != BluetoothProfile.STATE_CONNECTED)
                        worker.execute {
                            listening -= device
                        }
                }

                override fun onServiceAdded(status: Int, service: BluetoothGattService) {
                    if (service.uuid == shortUuid(0x180D))
                        server?.addService(
                            BluetoothGattService(shortUuid(0x180F), 0).apply {
                                addCharacteristic(battery)
                            }
                        )
                }

                override fun onDescriptorWriteRequest(
                    device: BluetoothDevice,
                    id: Int,
                    descriptor: BluetoothGattDescriptor,
                    prepared: Boolean,
                    answer: Boolean,
                    offset: Int,
                    value: ByteArray,
                ) {
                    worker.execute { listening += device }
                    if (answer)
                        server?.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, 0, value)
                }

                override fun onCharacteristicReadRequest(
                    device: BluetoothDevice,
                    id: Int,
                    offset: Int,
                    characteristic: BluetoothGattCharacteristic,
                ) {
                    server?.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, 0, byteArrayOf(82))
                }
            }
        server =
            manager.openGattServer(this, answers).apply {
                addService(
                    BluetoothGattService(shortUuid(0x180D), 0).apply { addCharacteristic(rate) }
                )
            }
        manager.adapter.bluetoothLeAdvertiser?.startAdvertising(
            AdvertiseSettings.Builder()
                .setConnectable(true)
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .build(),
            AdvertiseData.Builder().addServiceUuid(ParcelUuid(shortUuid(0x180D))).build(),
            AdvertiseData.Builder().setIncludeDeviceName(true).build(),
            advertising,
        )
        val bpm = intent.getIntExtra("bpm", 72)
        var count = 0
        worker.scheduleWithFixedDelay(
            {
                val now = bpm + (3 * kotlin.math.sin(count++ / 7.0)).toInt()
                val interval = 60 * 1024 / now
                // Beats per minute, on the skin, with one interval.
                val value =
                    byteArrayOf(0x16, now.toByte(), interval.toByte(), (interval shr 8).toByte())
                for (device in listening) server?.notifyCharacteristicChanged(
                    device,
                    rate,
                    false,
                    value,
                )
            },
            1,
            1,
            TimeUnit.SECONDS,
        )
    }

    private val advertising =
        object : AdvertiseCallback() {
            override fun onStartFailure(errorCode: Int) {
                Log.w(TAG, "advertising failed: $errorCode")
            }

            override fun onStartSuccess(settings: AdvertiseSettings) {
                Log.i(TAG, "advertising")
            }
        }

    override fun onDestroy() {
        worker.shutdownNow()
        getSystemService(BluetoothManager::class.java)
            ?.adapter
            ?.bluetoothLeAdvertiser
            ?.stopAdvertising(advertising)
        server?.close()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "KinoraDemo"
    }
}
