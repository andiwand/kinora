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
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val RECORDING = "/recording/"
private const val DONE = "/done/"
private const val DAY = "/day/"
private const val STRAP_DAY = "/strapday/"
private const val ASLEEP = "/asleep"
private const val SETTINGS = "/settings"
private const val BORROW = "/strap/borrow"
private const val AROUND = "/around"
/** Asked for again before it ends, so that a device that goes silent doesn't keep the strap. */
private const val BORROW_MS = 3 * 60_000L
/** So many days back the phone learns about nights it has missed. */
private const val ASLEEP_DAYS = 21L

suspend fun <T> Task<T>.wait(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}

/**
 * Exchanges data between watch and phone over the Wearable Data Layer. It keeps what it is given
 * until the other device has it, so nothing here has to try again. See "Sync" in spec/data.md.
 */
class Sync(private val context: Context, private val aroundChanged: () -> Unit = {}) {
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
                val all = library.store.minutes(from, to)
                val strap = all.filter { it.source == "s" && it.heartRate != null }
                if (strap.isNotEmpty())
                    put(STRAP_DAY + today.minusDays(back).toEpochDay(), urgent = false) {
                        dataMap.putLongArray("minute", strap.map { it.minute }.toLongArray())
                        dataMap.putFloatArray(
                            "heart",
                            strap.map { it.heartRate!!.toFloat() }.toFloatArray(),
                        )
                    }
                val rows = all.filter { it.source == "w" }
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
            // Longer than the days above, which wait one by one: this is a single item, and watch
            // and phone may be apart for a holiday.
            val asleep = library.store.asleep(today.minusDays(ASLEEP_DAYS).firstMinute())
            if (asleep.isNotEmpty())
                put(ASLEEP, urgent = false) {
                    dataMap.putLongArray("start", asleep.map { it.start }.toLongArray())
                    dataMap.putLongArray("stop", asleep.map { it.stop }.toLongArray())
                }
        }

    // Phone to watch

    suspend fun sendSettings() =
        quietly("settings") {
            val values = library.settings.forWatch(library.profile().weightKg)
            put(SETTINGS, urgent = true) {
                for ((key, value) in values) dataMap.putString(key, value)
            }
        }

    /** The next alarm and the rough place, for the watch face. The same again changes nothing. */
    suspend fun sendAround() =
        quietly("around") {
            val around = Around.of(context)
            put(AROUND, urgent = true) {
                dataMap.putLong("alarm", around.ownAlarm)
                around.place?.let { (latitude, longitude) ->
                    dataMap.putFloat("latitude", latitude)
                    dataMap.putFloat("longitude", longitude)
                    dataMap.putLong("placeTime", around.placeTime)
                }
            }
        }

    private suspend fun done(id: String) =
        put(DONE + id, urgent = false) { dataMap.putBoolean("done", true) }

    /**
     * Runs while the phone wants the strap. The watch holds it all day, and most straps talk to one
     * device at a time only, so the watch is asked to let go when none comes.
     */
    suspend fun borrowStrap(patienceMs: Long) {
        if (library.settings.data.value.strapAddress == null) return
        // It may also get lost later on, and then the watch is quicker to find it.
        while (
            withTimeoutOrNull(patienceMs) { StrapLink.now.first { it.connected } } != null
        ) StrapLink.now.first { !it.connected }
        while (true) {
            quietly("strap") {
                val messages = Wearable.getMessageClient(context)
                for (node in Wearable.getNodeClient(context).connectedNodes.wait()) messages
                    .sendMessage(node.id, BORROW, ByteArray(0))
                    .wait()
            }
            delay(BORROW_MS * 2 / 3)
        }
    }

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
        // The oldest day something was new for.
        var oldest: Long? = null
        for (item in items) if (item.uri.host != own)
            try {
                val day = receive(item) ?: continue
                oldest = minOf(day, oldest ?: day)
            } catch (e: ApiException) {
                Log.w("Kinora", "${item.uri.path}: ${e.statusCode}")
            } catch (e: IOException) {
                Log.w("Kinora", "${item.uri.path}", e)
            }
        if (oldest != null)
            library.review((LocalDate.now().toEpochDay() - oldest).coerceIn(2, ASLEEP_DAYS))
    }

    /** Returns the first day whose minutes or nights may look different now. */
    private suspend fun receive(item: DataMapItem): Long? {
        val path = item.uri.path ?: return null
        when {
            path.startsWith(DAY) -> {
                receiveOther(item)
                return path.removePrefix(DAY).toLongOrNull()
            }
            path.startsWith(STRAP_DAY) -> {
                receiveOther(item)
                return path.removePrefix(STRAP_DAY).toLongOrNull()
            }
            path == ASLEEP -> {
                val start = item.dataMap.getLongArray("start") ?: return null
                val stop = item.dataMap.getLongArray("stop") ?: return null
                val rows = start.indices.map { AsleepRow(start[it], stop[it]) }
                val known = library.store.asleep(rows.minOfOrNull { it.start } ?: return null)
                // Most of them were here the last time too.
                val new = rows - known.toSet()
                library.store.putAsleep(new)
                return new.minOfOrNull { it.stop }
                    ?.let {
                        Instant.ofEpochSecond(it * 60)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .toEpochDay()
                    }
            }
            else -> receiveOther(item)
        }
        return null
    }

    private suspend fun receiveOther(item: DataMapItem) {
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
                library.putMinutes(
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
            path.startsWith(STRAP_DAY) -> {
                val minutes = map.getLongArray("minute") ?: return
                val heart = map.getFloatArray("heart") ?: return
                library.putMinutes(
                    minutes.indices.map { i ->
                        MinuteRow(minutes[i], "s", 0, 0.0, 0.0, 0.0, heart[i].toInt())
                    }
                )
                val day = path.removePrefix(STRAP_DAY).toLongOrNull() ?: return
                if (day < LocalDate.now().toEpochDay() - 2) client.deleteDataItems(item.uri).wait()
            }
            path == AROUND -> {
                val around = Around.of(context)
                around.phoneAlarm = map.getLong("alarm")
                if (map.containsKey("latitude"))
                    around.wasAt(
                        map.getFloat("latitude"),
                        map.getFloat("longitude"),
                        map.getLong("placeTime"),
                    )
                aroundChanged()
            }
            path == SETTINGS ->
                library.settings.fromPhone(
                    map.keySet().associateWith { map.getString(it).orEmpty() }
                )
        }
    }
}

/** Woken by the system when the other device has something new. */
open class SyncService : WearableListenerService() {
    /** The other device wants the strap for so long. */
    protected open fun lend(lengthMs: Long) = Unit

    /** The phone knows another alarm or place. */
    protected open fun aroundChanged() = Unit

    override fun onMessageReceived(message: MessageEvent) {
        if (message.path == BORROW) lend(BORROW_MS)
    }

    // Runs on a thread of its own, and the system waits for it to return.
    override fun onDataChanged(events: DataEventBuffer) {
        val items =
            events
                .filter { it.type == DataEvent.TYPE_CHANGED }
                .map { DataMapItem.fromDataItem(it.dataItem.freeze()) }
        runBlocking {
            try {
                Sync(this@SyncService, ::aroundChanged).receive(items)
            } catch (e: ApiException) {
                Log.w("Kinora", "sync: ${e.statusCode}")
            }
        }
    }
}
