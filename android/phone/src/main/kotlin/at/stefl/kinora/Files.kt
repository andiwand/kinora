package at.stefl.kinora

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import at.stefl.kinora.core.Archive
import at.stefl.kinora.core.readExchange
import at.stefl.kinora.core.writeGpx
import at.stefl.kinora.shared.KinoraDatabase
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Settings
import at.stefl.kinora.shared.WorkoutRow
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Data that leaves or enters the app as files, only where the user points to. */
object Files {
    suspend fun shareGpx(context: Context, row: WorkoutRow, title: String): Intent? {
        val library = Library.of(context)
        val result = library.result(row.id) ?: return null
        val info = library.merged(row.id)?.info ?: return null
        return send(context, "kinora-${row.startedAt}.gpx", "application/gpx+xml") {
            it.writeText(writeGpx(title, info, result))
        }
    }

    suspend fun sharePicture(context: Context, row: WorkoutRow, picture: Bitmap): Intent =
        send(context, "kinora-${row.startedAt}.png", "image/png") { file ->
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

    /** Lets the user choose who gets a file. The one before is deleted. */
    private suspend fun send(
        context: Context,
        name: String,
        type: String,
        fill: (File) -> Unit,
    ): Intent {
        val file =
            withContext(Dispatchers.IO) {
                val folder = File(context.cacheDir, "share").apply { mkdirs() }
                folder.listFiles()?.forEach { it.delete() }
                File(folder, name).apply(fill)
            }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(type)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The list of apps shows it from here.
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, null)
    }

    /** What came of an import: workouts read, and files that Kinora can't read. */
    data class Imported(val read: Int, val failed: Int)

    /** Whether an import, a backup or a restore is under way. One at a time. */
    val busy: StateFlow<Boolean>
        field = MutableStateFlow(false)

    suspend fun whileBusy(block: suspend () -> Unit) {
        if (!busy.compareAndSet(expect = false, update = true)) return
        try {
            block()
        } finally {
            busy.value = false
        }
    }

    /** How many workouts the import under way has read. Null when there is none. */
    val importing: StateFlow<Int?>
        field = MutableStateFlow<Int?>(null)

    /**
     * Reads GPX and TCX files, packed or not, alone or many in a ZIP, and what Google Health put
     * into a Google Takeout.
     */
    suspend fun import(context: Context, uris: List<Uri>): Imported =
        try {
            importing.value = 0
            take(context, uris)
        } finally {
            importing.value = null
        }

    private suspend fun take(context: Context, uris: List<Uri>): Imported =
        withContext(Dispatchers.IO) {
            var read = 0
            var failed = 0
            suspend fun take(input: InputStream) {
                if (one(context, input)) importing.value = ++read else failed++
            }
            // An archive is read where it lies, if it can be: a Takeout is large.
            val open = mutableListOf<Closeable>()
            val rest = mutableListOf<Uri>()
            val archives = mutableListOf<Archive>()
            try {
                for (uri in uris) {
                    val archive = archive(context, uri, open)
                    if (archive == null) rest += uri else archives += archive
                }
                val health =
                    HealthExport(Library.of(context), archives) { importing.value = ++read }
                health.take()
                failed += health.failed
                for (archive in archives) for (entry in archive.entries) {
                    val name = entry.name.lowercase()
                    if (READABLE.any(name::endsWith))
                        try {
                            archive.open(entry).use { take(it) }
                        } catch (e: IOException) {
                            Log.w("Kinora", "import", e)
                            failed++
                        }
                    else if (FIT.any(name::endsWith)) failed++
                }
            } catch (e: IOException) {
                Log.w("Kinora", "import", e)
                failed++
            } finally {
                open.forEach(Closeable::close)
            }
            for (uri in rest) try {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    val input = BufferedInputStream(raw)
                    input.mark(4)
                    val zip = input.read() == 'P'.code && input.read() == 'K'.code
                    input.reset()
                    if (!zip) take(input)
                    else
                        ZipInputStream(input).use { archive ->
                            while (true) {
                                val name = archive.nextEntry?.name?.lowercase() ?: break
                                if (READABLE.any(name::endsWith)) take(Unclosed(archive))
                                else if (FIT.any(name::endsWith)) failed++
                            }
                        }
                }
            } catch (e: IOException) {
                // The rest of this file is damaged. What was read stays.
                Log.w("Kinora", "import", e)
                failed++
            }
            Library.of(context).learnMaximum()
            Imported(read, failed)
        }

    /** Null for what is no ZIP file, or comes from a place that only gives it from the start. */
    private fun archive(context: Context, uri: Uri, open: MutableList<Closeable>): Archive? =
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.let { descriptor ->
                open += descriptor
                Archive.open(FileInputStream(descriptor.fileDescriptor).channel)
            }
        } catch (e: IOException) {
            Log.i("Kinora", "import: not where it lies", e)
            null
        }

    private suspend fun one(context: Context, input: InputStream): Boolean {
        val exchanged =
            try {
                val buffered = BufferedInputStream(input)
                buffered.mark(4)
                val packed = buffered.read() == 0x1f && buffered.read() == 0x8b
                buffered.reset()
                val text = upTo(LARGEST, if (packed) GZIPInputStream(buffered) else buffered)
                // Strava puts spaces before the XML declaration of its TCX files, which no parser
                // accepts.
                val from = text.indexOfFirst { it == '<'.code.toByte() }.coerceAtLeast(0)
                readExchange(text.inputStream(from, text.size - from))
            } catch (e: IOException) {
                Log.w("Kinora", "import", e)
                null
            }
        return exchanged != null &&
            Library.of(context).import(exchanged.recording, exchanged.metres) != null
    }

    /** Reads everything, but gives up on what can't be a workout: a film, or a trap. */
    private fun upTo(limit: Int, input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return out.toByteArray()
            if (out.size() + count > limit) throw IOException("too large")
            out.write(buffer, 0, count)
        }
    }

    /** A parser closes what it reads, and that would end the whole archive. */
    private class Unclosed(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    private fun parts(context: Context): List<Pair<String, File>> {
        val recordings = File(context.filesDir, Library.FOLDER)
        return recordings
            .listFiles { f -> f.extension == "txt" }
            .orEmpty()
            .map { "${Library.FOLDER}/${it.name}" to it } +
            (KinoraDatabase.NAME to context.getDatabasePath(KinoraDatabase.NAME)) +
            (SETTINGS to settingsFile(context))
    }

    private fun settingsFile(context: Context) =
        File(context.dataDir, "shared_prefs/${Settings.FILE}.xml")

    suspend fun backup(context: Context, uri: Uri) {
        Library.of(context).settleDatabase()
        withContext(Dispatchers.IO) {
            val out =
                context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("$uri")
            ZipOutputStream(out).use { zip ->
                for ((name, file) in parts(context)) {
                    if (!file.exists()) continue
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun aside(context: Context) = File(context.noBackupFilesDir, "restore")

    /**
     * Replaces everything with a backup. Unpacks and checks it to the side, then starts the app
     * again: [finishRestore] puts it in place before the database is opened. Returns false when it
     * is no whole backup, and then nothing has changed.
     */
    suspend fun restore(context: Context, uri: Uri): Boolean {
        val aside = aside(context)
        val fine =
            withContext(Dispatchers.IO) {
                try {
                        unpack(context, uri, aside) && whole(aside) && opens(context, aside)
                    } catch (e: IOException) {
                        Log.w("Kinora", "restore", e)
                        false
                    } catch (e: SQLiteException) {
                        Log.w("Kinora", "restore", e)
                        false
                    }
                    .also { if (!it) aside.deleteRecursively() }
            }
        if (!fine) return false
        withContext(Dispatchers.IO) { File(aside, READY).createNewFile() }
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        exitProcess(0)
    }

    private fun unpack(context: Context, uri: Uri, aside: File): Boolean {
        aside.deleteRecursively()
        File(aside, Library.FOLDER).mkdirs()
        val input = context.contentResolver.openInputStream(uri) ?: return false
        ZipInputStream(input).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                // Only what a backup of Kinora has, in exactly the place where it has it.
                if (name != KinoraDatabase.NAME && name != SETTINGS && !RECORDING.matches(name))
                    return false
                File(aside, name).outputStream().use { zip.copyTo(it) }
            }
        }
        return true
    }

    /** Is the database sound, of a version we know, and has every recording its file? */
    private fun whole(aside: File): Boolean {
        val file = File(aside, KinoraDatabase.NAME)
        if (!file.exists()) return false
        val sound =
            SQLiteDatabase.openDatabase(
                    file.path,
                    null,
                    SQLiteDatabase.OPEN_READWRITE,
                    // The usual handler deletes a broken database. This one only says so.
                    { throw SQLiteException("broken") },
                )
                .use { database ->
                    val check =
                        database.rawQuery("PRAGMA quick_check", null).use {
                            it.moveToFirst() && it.getString(0) == "ok"
                        }
                    check &&
                        database.version in 1..KinoraDatabase.VERSION &&
                        database.rawQuery("SELECT id FROM recording", null).use {
                            var all = true
                            while (it.moveToNext()) all =
                                all &&
                                    File(aside, "${Library.FOLDER}/${it.getString(0)}.txt").exists()
                            all
                        }
                }
        for (end in listOf("-wal", "-shm")) File(file.path + end).delete()
        return sound
    }

    /** Room knows best whether it can open it, and brings an older one up to date. */
    private suspend fun opens(context: Context, aside: File): Boolean {
        val database = KinoraDatabase.open(context, File(aside, KinoraDatabase.NAME).path)
        try {
            database.store().workouts()
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use {
                it.moveToFirst()
            }
            return true
        } catch (e: IllegalStateException) {
            Log.w("Kinora", "restore", e)
            return false
        } finally {
            database.close()
        }
    }

    /**
     * The second half of [restore]. Every step is a rename, and after a crash the next start does
     * the ones that are missing. The old data goes only when the new is in place.
     */
    fun finishRestore(context: Context) {
        val aside = aside(context)
        if (!File(aside, READY).exists()) return
        val old = File(aside, "old").apply { mkdirs() }
        val database = context.getDatabasePath(KinoraDatabase.NAME)
        database.parentFile?.mkdirs()
        val sides =
            listOf("-wal", "-shm").map { KinoraDatabase.NAME + it to File(database.path + it) }
        val parts =
            listOf(
                Library.FOLDER to File(context.filesDir, Library.FOLDER),
                SETTINGS to settingsFile(context),
                KinoraDatabase.NAME to database,
            )
        fun away(name: String, target: File) = !target.exists() || target.renameTo(File(old, name))
        fun swap(name: String, target: File): Boolean {
            val new = File(aside, name)
            if (!new.exists()) return true
            target.parentFile?.mkdirs()
            return away(name, target) && new.renameTo(target)
        }
        val fine =
            (!File(aside, KinoraDatabase.NAME).exists() ||
                sides.all { away(it.first, it.second) }) && parts.all { swap(it.first, it.second) }
        if (!fine) {
            Log.e("Kinora", "restore: the old data goes back")
            for ((name, target) in parts + sides) {
                val was = File(old, name)
                if (!was.exists()) continue
                if (target.exists()) target.renameTo(File(aside, name))
                if (!was.renameTo(target)) return
            }
        }
        aside.deleteRecursively()
    }

    private const val SETTINGS = "settings.xml"
    private const val READY = "ready"
    /** A day of recording is about 10 MB. */
    private const val LARGEST = 64 * 1024 * 1024
    // Google calls many other files something with ".fit" in the middle.
    private val FIT = listOf(".fit", ".fit.gz")
    private val READABLE = listOf(".gpx", ".tcx", ".gpx.gz", ".tcx.gz")
    private val RECORDING = Regex("${Library.FOLDER}/[A-Za-z0-9_-]+\\.txt")
}
