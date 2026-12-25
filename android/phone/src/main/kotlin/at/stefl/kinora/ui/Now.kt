package at.stefl.kinora.ui

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import at.stefl.kinora.shared.minuteTicks
import java.time.LocalDate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The date, also of a page that stays open over midnight. */
@Composable
fun today(): LocalDate {
    val days = remember { minuteTicks().map { LocalDate.now() }.distinctUntilChanged() }
    val day by days.collectAsState(LocalDate.now())
    return day
}

/** Whether Bluetooth is switched on, now and whenever it changes. */
@Composable
fun bluetoothOn(): Boolean {
    val context = LocalContext.current
    fun read() = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
    var on by remember { mutableStateOf(read()) }
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    on = read()
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    return on
}
