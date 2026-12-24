package at.stefl.kinora

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import at.stefl.kinora.core.readExchange
import at.stefl.kinora.core.writeGpx
import at.stefl.kinora.shared.KinoraDatabase
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Settings
import at.stefl.kinora.shared.WorkoutRow
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Data that leaves or enters the app as files, only where the user points to. */
object Files {
    suspend fun shareGpx(context: Context, row: WorkoutRow, title: String): Intent? {
        val library = Library.of(context)
        val result = library.result(row.id) ?: return null
        val info = library.merged(row.id)?.info ?: return null
        val file =
            withContext(Dispatchers.IO) {
                val folder = File(context.cacheDir, "share").apply { mkdirs() }
                folder.listFiles()?.forEach { it.delete() }
                File(folder, "kinora-${row.startedAt}.gpx").apply {
                    writeText(writeGpx(title, info, result))
                }
            }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND)
                .setType("application/gpx+xml")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            null,
        )
    }

    /**
     * Reads GPX and TCX files, packed or not, and whole exports of Strava or Google. Returns how
     * many.
     */
    suspend fun import(context: Context, uris: List<Uri>): Int {
        var count = 0
        for (uri in uris) {
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { raw ->
                    val input = BufferedInputStream(raw)
                    input.mark(4)
                    val zip = input.read() == 'P'.code && input.read() == 'K'.code
                    input.reset()
                    if (!zip) count += one(context, input)
                    else
                        ZipInputStream(input).use { archive ->
                            while (true) {
                                val entry = archive.nextEntry ?: break
                                val name = entry.name.lowercase()
                                if (
                                    listOf(".gpx", ".tcx", ".gpx.gz", ".tcx.gz")
                                        .none(name::endsWith)
                                )
                                    continue
                                count += one(context, Unclosed(archive))
                            }
                        }
                }
            }
        }
        return count
    }

    private suspend fun one(context: Context, input: InputStream): Int {
        val buffered = BufferedInputStream(input)
        buffered.mark(4)
        val packed = buffered.read() == 0x1f && buffered.read() == 0x8b
        buffered.reset()
        // Strava puts spaces before the XML declaration of its TCX files, which no parser accepts.
        val text = (if (packed) GZIPInputStream(buffered) else buffered).readBytes()
        val from = text.indexOfFirst { it == '<'.code.toByte() }.coerceAtLeast(0)
        val recording = readExchange(text.inputStream(from, text.size - from)) ?: return 0
        return if (Library.of(context).import(recording) != null) 1 else 0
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
            ("settings.xml" to settingsFile(context))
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

    /**
     * Replaces everything with a backup, then ends the app, because the old database is still open.
     * Unpacks to the side first: a broken file must not cost the data that is there.
     */
    suspend fun restore(context: Context, uri: Uri): Boolean {
        val aside = File(context.cacheDir, "restore")
        val complete =
            withContext(Dispatchers.IO) {
                aside.deleteRecursively()
                File(aside, Library.FOLDER).mkdirs()
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        ZipInputStream(input).use { zip ->
                            while (true) {
                                val entry = zip.nextEntry ?: break
                                val name = File(entry.name).name
                                val target =
                                    if (entry.name.startsWith("${Library.FOLDER}/"))
                                        File(aside, "${Library.FOLDER}/$name")
                                    else File(aside, name)
                                target.outputStream().use { zip.copyTo(it) }
                            }
                        }
                    }
                } catch (_: IOException) {
                    return@withContext false
                }
                File(aside, KinoraDatabase.NAME).exists()
            }
        if (!complete) return false
        withContext(Dispatchers.IO) {
            val database = context.getDatabasePath(KinoraDatabase.NAME)
            for (end in listOf("-wal", "-shm")) File(database.path + end).delete()
            File(aside, KinoraDatabase.NAME).copyTo(database, overwrite = true)
            val folder = File(context.filesDir, Library.FOLDER)
            folder.deleteRecursively()
            File(aside, Library.FOLDER).copyRecursively(folder, overwrite = true)
            File(aside, "settings.xml")
                .takeIf { it.exists() }
                ?.copyTo(settingsFile(context), overwrite = true)
            aside.deleteRecursively()
        }
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        exitProcess(0)
    }
}
