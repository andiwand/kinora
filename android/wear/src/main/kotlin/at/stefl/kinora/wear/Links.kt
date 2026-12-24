package at.stefl.kinora.wear

import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import android.util.Log
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import at.stefl.kinora.shared.wait
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Whether the watch has its phone and a Wi-Fi. See spec/watchface.md. */
object Links {
    /** The phone: 0 out of reach, 1 only over the internet, 2 near. Together with [WIFI]. */
    const val WIFI = 4
    /** The end of the range. By it the face knows a real answer from the one of a locked watch. */
    const val MOST = 8

    suspend fun now(context: Context): Int = phone(context) + if (wifi(context)) WIFI else 0

    private suspend fun phone(context: Context): Int =
        try {
            val nodes =
                withTimeoutOrNull(5_000) {
                    Wearable.getNodeClient(context).connectedNodes.wait()
                }
            when {
                nodes.isNullOrEmpty() -> 0
                nodes.any { it.isNearby } -> 2
                else -> 1
            }
        } catch (e: ApiException) {
            Log.w("Kinora", "phone: ${e.statusCode}")
            0
        }

    // The one in use may be the phone while a Wi-Fi is there as well, so all are asked.
    @Suppress("DEPRECATION")
    private fun wifi(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.allNetworks.any {
            manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ==
                true
        }
    }

    /**
     * The system wakes the app for a new Wi-Fi, and for Bluetooth. That a Wi-Fi is gone it only
     * says while the app runs; else the face asks again after some minutes.
     */
    fun follow(context: Context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val wifi =
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val wake =
            PendingIntent.getBroadcast(
                context,
                3,
                Intent(context, LinkReceiver::class.java),
                // The system writes the network into it.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        manager.registerNetworkCallback(wifi, wake)
        manager.registerNetworkCallback(
            wifi,
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = Sources.refreshLinks(context)

                override fun onLost(network: Network) = Sources.refreshLinks(context)
            },
        )
    }
}

/** A Wi-Fi or a Bluetooth device came or went. */
class LinkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val known =
            setOf(
                null,
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED,
            )
        if (intent.action !in known) return
        val app = context.applicationContext
        val pending = goAsync()
        WearApp.scope.launch {
            try {
                // Google's services need a moment to notice the phone.
                delay(4_000)
                Sources.refreshLinks(app)
            } finally {
                pending.finish()
            }
        }
    }
}

class LinkSource : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, 2)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        data(request.complicationType, Links.now(this))

    private fun data(type: ComplicationType, links: Int): ComplicationData? {
        if (type != ComplicationType.RANGED_VALUE) return null
        val text = PlainComplicationText.Builder(getString(R.string.source_links)).build()
        return RangedValueComplicationData.Builder(
                links.toFloat(),
                0f,
                Links.MOST.toFloat(),
                text,
            )
            .setText(text)
            .setTapAction(
                PendingIntent.getActivity(
                    this,
                    4,
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()
    }
}
