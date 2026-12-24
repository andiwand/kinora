package at.stefl.kinora.shared

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val RECORDING = "/recording/"
private const val DONE = "/done/"
private const val DAY = "/day/"
private const val ASLEEP = "/asleep"
private const val SETTINGS = "/settings"

suspend fun <T> Task<T>.wait(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

/**
 * Exchanges data between watch and phone over the Wearable Data Layer. It keeps what it is given
 * until the other device has it, so nothing here has to try again. See "Sync" in spec/data.md.
 */
class Sync(private val context: Context) {
    private val library = Library.of(context)
    private val client = Wearable.getDataClient(context)

    private suspend fun put(path: String, urgent: Boolean, fill: PutDataMapRequest.() -> Unit) {
        val request = PutDataMapRequest.create(path).apply(fill).asPutDataRequest()
        client.putDataItem(if (urgent) request.setUrgent() else request).wait()
    }

    /** Without a phone, or without Google's services, there is simply nobody to talk to. */
    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ApiException) {
            Log.w("Kinora", "$what: ${e.statusCode}")
        }
    }

    // Watch to phone

    suspend fun sendRecordings() =
        quietly("recordings") {
            for (row in library.store.undelivered()) {
                val packed =
                    withContext(Dispatchers.IO) {
                        val bytes = ByteArrayOutputStream()
                        GZIPOutputStream(bytes).use { out ->
                            library.open(row.id).use { it.copyTo(out) }
                        }
                        bytes.toByteArray()
                    }
                put(RECORDING + row.id, urgent = true) {
                    dataMap.putAsset("file", Asset.createFromBytes(packed))
                }
            }
        }

    suspend fun sendDays(days: Long = 1) =
        quietly("days") {
            val today = LocalDate.now()
            for (back in 0..days) {
                val from = today.minusDays(back).firstMinute()
                val to = today.minusDays(back - 1).firstMinute()
                val rows = library.store.minutes(from, to).filter { it.source == "w" }
                if (rows.isEmpty()) continue
                put(DAY + today.minusDays(back).toEpochDay(), urgent = false) {
                    dataMap.putLongArray("minute", rows.map { it.minute }.toLongArray())
                    dataMap.putFloatArray("steps", rows.map { it.steps.toFloat() }.toFloatArray())
                    dataMap.putFloatArray("floors", rows.map { it.floors.toFloat() }.toFloatArray())
                    dataMap.putFloatArray("metres", rows.map { it.metres.toFloat() }.toFloatArray())
                    dataMap.putFloatArray("energy", rows.map { it.energy.toFloat() }.toFloatArray())
                    dataMap.putFloatArray(
                        "heart",
                        rows.map { it.heartRate?.toFloat() ?: 0f }.toFloatArray(),
                    )
                }
            }
            val asleep = library.store.asleep(today.minusDays(3).firstMinute())
            if (asleep.isNotEmpty())
                put(ASLEEP, urgent = false) {
                    dataMap.putLongArray("start", asleep.map { it.start }.toLongArray())
                    dataMap.putLongArray("stop", asleep.map { it.stop }.toLongArray())
                }
        }

    // Phone to watch

    suspend fun sendSettings() =
        quietly("settings") {
            put(SETTINGS, urgent = true) {
                for ((key, value) in library.settings.forWatch()) dataMap.putString(key, value)
            }
        }

    private suspend fun done(id: String) =
        put(DONE + id, urgent = false) { dataMap.putBoolean("done", true) }

    // Both

    /**
     * Takes in what is still lying there: the system reports each change once, and that time
     * something may have gone wrong.
     */
    suspend fun catchUp() =
        quietly("catching up") {
            val buffer = client.dataItems.wait()
            val items =
                try {
                    buffer.map { DataMapItem.fromDataItem(it.freeze()) }
                } finally {
                    buffer.release()
                }
            receive(items)
        }

    /** One bad item doesn't keep the others out. */
    suspend fun receive(items: List<DataMapItem>) {
        val own = Wearable.getNodeClient(context).localNode.wait().id
        var days = false
        for (item in items) if (item.uri.host != own)
            try {
                receive(item)
                val path = item.uri.path.orEmpty()
                days = days || path == ASLEEP || path.startsWith(DAY)
            } catch (e: ApiException) {
                Log.w("Kinora", "${item.uri.path}: ${e.statusCode}")
            } catch (e: IOException) {
                Log.w("Kinora", "${item.uri.path}", e)
            }
        if (days) library.review()
    }

    private suspend fun receive(item: DataMapItem) {
        val path = item.uri.path ?: return
        val map = item.dataMap
        when {
            path.startsWith(RECORDING) -> {
                val id = path.removePrefix(RECORDING)
                if (library.store.recording(id) != null) return done(id)
                val asset = map.getAsset("file") ?: return
                val stream = client.getFdForAsset(asset).wait().inputStream
                val workout = GZIPInputStream(stream).use { library.receive(id, it) }
                // Only now may the watch let go of it.
                if (workout != null) done(id)
            }
            path.startsWith(DONE) -> {
                val id = path.removePrefix(DONE)
                library.store.setDelivered(id)
                client
                    .deleteDataItems(Uri.Builder().scheme("wear").path(RECORDING + id).build())
                    .wait()
                client.deleteDataItems(item.uri).wait()
            }
            path.startsWith(DAY) -> {
                val minutes = map.getLongArray("minute") ?: return
                fun column(name: String) = map.getFloatArray(name) ?: FloatArray(minutes.size)
                val steps = column("steps")
                val floors = column("floors")
                val metres = column("metres")
                val energy = column("energy")
                val heart = column("heart")
                library.store.putMinutes(
                    minutes.indices.map { i ->
                        MinuteRow(
                            minutes[i],
                            "w",
                            steps[i].toInt(),
                            floors[i].toDouble(),
                            metres[i].toDouble(),
                            energy[i].toDouble(),
                            heart[i].toInt().takeIf { it > 0 },
                        )
                    }
                )
                // The watch may still send these days again. Older ones have said everything.
                val day = path.removePrefix(DAY).toLongOrNull() ?: return
                if (day < LocalDate.now().toEpochDay() - 2) client.deleteDataItems(item.uri).wait()
            }
            path == ASLEEP -> {
                val start = map.getLongArray("start") ?: return
                val stop = map.getLongArray("stop") ?: return
                library.store.putAsleep(start.indices.map { AsleepRow(start[it], stop[it]) })
            }
            path == SETTINGS ->
                library.settings.fromPhone(
                    map.keySet().associateWith { map.getString(it).orEmpty() }
                )
        }
    }
}

/** Woken by the system when the other device has something new. */
class SyncService : WearableListenerService() {
    // Runs on a thread of its own, and the system waits for it to return.
    override fun onDataChanged(events: DataEventBuffer) {
        val items =
            events
                .filter { it.type == DataEvent.TYPE_CHANGED }
                .map { DataMapItem.fromDataItem(it.dataItem.freeze()) }
        runBlocking {
            try {
                Sync(this@SyncService).receive(items)
            } catch (e: ApiException) {
                Log.w("Kinora", "sync: ${e.statusCode}")
            }
        }
    }
}
