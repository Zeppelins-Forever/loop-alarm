package com.cornetum.loopalarm.system

import android.content.Context
import android.net.Uri
import com.cornetum.loopalarm.BuildConfig
import com.cornetum.loopalarm.core.Backup
import com.cornetum.loopalarm.core.BackupFile
import com.cornetum.loopalarm.core.ExportKind
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.data.Store
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Reads and writes backup files: a .zip with `loopalarm.json` and, optionally, `sounds/<file>`
 * for each imported sound. Call from a background thread.
 */
object BackupIO {
    private const val MANIFEST = "loopalarm.json"
    private const val SOUNDS_DIR = "sounds/"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    data class ExportResult(val sounds: Int, val audioFiles: Int, val linked: Int, val alarms: Int)

    fun export(context: Context, uri: Uri, kind: ExportKind): ExportResult {
        val st = Store.get(context)
        val file = Backup.build(st, kind, System.currentTimeMillis(), BuildConfig.VERSION_NAME)
        var audio = 0
        // "wt" truncates an existing file; some storage providers only accept "w".
        val stream = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull() ?: context.contentResolver.openOutputStream(uri, "w")!!
        stream.use { out ->
            ZipOutputStream(out.buffered()).use { zip ->
                zip.setLevel(Deflater.BEST_SPEED)  // audio is already compressed
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(json.encodeToString(BackupFile.serializer(), file).encodeToByteArray())
                zip.closeEntry()
                if (file.includesAudio) {
                    val dir = Store.soundsDir(context)
                    for (s in file.sounds.filter { it.source == SoundSource.IMPORTED }) {
                        val f = File(dir, s.location)
                        if (!f.canRead()) continue
                        zip.putNextEntry(ZipEntry(SOUNDS_DIR + s.location))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        audio++
                    }
                }
            }
        }
        return ExportResult(file.sounds.size, audio, file.sounds.count { it.source == SoundSource.LINKED }, file.alarms.size)
    }

    /** What's in a backup file, without importing anything yet. */
    data class Preview(val file: BackupFile, val audioNames: Set<String>)

    /** Throws IllegalArgumentException with a readable message if this isn't a LoopAlarm backup. */
    fun read(context: Context, uri: Uri): Preview {
        var manifest: BackupFile? = null
        val audio = HashSet<String>()
        context.contentResolver.openInputStream(uri)!!.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    when {
                        e.name == MANIFEST -> manifest = runCatching { json.decodeFromString(BackupFile.serializer(), zip.readBytes().decodeToString()) }.getOrNull()
                        e.name.startsWith(SOUNDS_DIR) -> audio += e.name.removePrefix(SOUNDS_DIR)
                    }
                }
            }
        }
        val m = manifest ?: throw IllegalArgumentException("This isn't a LoopAlarm backup file.")
        require(m.app == BackupFile.APP) { "This isn't a LoopAlarm backup file." }
        require(m.format <= BackupFile.FORMAT) { "This backup was made by a newer version of LoopAlarm. Update the app first." }
        return Preview(m, audio)
    }

    fun import(context: Context, uri: Uri, preview: Preview, opts: Backup.Options): Backup.Report {
        val now = System.currentTimeMillis()
        val audioOk = { s: com.cornetum.loopalarm.core.Sound -> Backup.isSafeFileName(s.location) && s.location in preview.audioNames }

        // 1. Copy the audio files that will be added (before saving, so they exist when referenced).
        val plan = Backup.merge(Store.get(context), preview.file, opts, audioOk, now)
        val wanted = plan.audioToCopy.map { it.location }.toSet()
        if (wanted.isNotEmpty()) {
            val dir = Store.soundsDir(context)
            context.contentResolver.openInputStream(uri)!!.use { input ->
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val name = e.name.removePrefix(SOUNDS_DIR)
                        // Zip entries are untrusted: only plain file names we asked for, never paths.
                        if (!e.name.startsWith(SOUNDS_DIR) || name !in wanted || !Backup.isSafeFileName(name)) continue
                        File(dir, name).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        }

        // 2. Merge into the current state (recomputed inside update in case anything changed meanwhile).
        var report = plan.report
        Store.update(context) { cur ->
            val p = Backup.merge(cur, preview.file, opts, audioOk, now)
            report = p.report
            p.state
        }
        return report
    }
}
