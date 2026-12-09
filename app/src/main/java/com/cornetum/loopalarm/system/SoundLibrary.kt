package com.cornetum.loopalarm.system

import androidx.core.net.toUri
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import com.cornetum.loopalarm.core.AppState
import com.cornetum.loopalarm.core.Pools
import com.cornetum.loopalarm.core.Sound
import com.cornetum.loopalarm.core.SoundChoice
import com.cornetum.loopalarm.core.SoundSource
import com.cornetum.loopalarm.core.newId
import com.cornetum.loopalarm.data.Store
import java.io.File

/** Adding, checking and removing sounds. Runs file work on the caller's thread: call off the main thread. */
object SoundLibrary {
    private const val TAG = "LoopAlarm.Sounds"

    data class Info(val name: String, val mimeType: String, val sizeBytes: Long, val durationMs: Long, val playable: Boolean)

    /** Reads name, size, duration, and checks the phone has a decoder for the audio. */
    fun inspect(context: Context, uri: Uri): Info {
        var name = "Sound"
        var size = 0L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        var duration = 0L
        var mime = context.contentResolver.getType(uri) ?: ""
        try {
            MediaMetadataRetriever().use { r ->
                r.setDataSource(context, uri)
                duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.let { if (mime.isBlank()) mime = it }
            }
        } catch (e: Exception) { Log.w(TAG, "metadata unreadable: $name", e) }
        return Info(name.substringBeforeLast('.').ifBlank { name }, mime, size, duration, canDecode(context, uri))
    }

    /** True if the file contains an audio track that the phone can decode. */
    private fun canDecode(context: Context, uri: Uri): Boolean {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(context, uri, null)
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            (0 until ex.trackCount).any { i ->
                val f = ex.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (!m.startsWith("audio/")) return@any false
                // Raw PCM (WAV) needs no decoder.
                m == "audio/raw" || codecs.findDecoderForFormat(f) != null
            }
        } catch (e: Exception) {
            false
        } finally {
            ex.release()
        }
    }

    /** Copies the file into the app's own storage. */
    fun import(context: Context, uri: Uri, info: Info): Sound {
        val id = newId()
        val ext = (info.name.substringAfterLast('.', "").takeIf { it.length in 1..5 }
            ?: android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(info.mimeType) ?: "audio")
        val file = File(Store.soundsDir(context), "$id.$ext")
        context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        return Sound(id, info.name, SoundSource.IMPORTED, file.name, info.durationMs, info.mimeType,
            file.length(), playable = info.playable, addedAt = System.currentTimeMillis())
    }

    /** Keeps a reference to the file where it is. */
    fun link(context: Context, uri: Uri, info: Info): Sound {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Sound(newId(), info.name, SoundSource.LINKED, uri.toString(), info.durationMs, info.mimeType,
            info.sizeBytes, playable = info.playable, addedAt = System.currentTimeMillis())
    }

    /** Points an existing linked sound at a different file, keeping its id (so pools and alarms keep it). */
    fun relink(context: Context, sound: Sound, uri: Uri) {
        val info = inspect(context, uri)
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Store.update(context) { st ->
            st.copy(sounds = st.sounds.map {
                if (it.id == sound.id) it.copy(location = uri.toString(), durationMs = info.durationMs, mimeType = info.mimeType,
                    sizeBytes = info.sizeBytes, playable = info.playable) else it
            })
        }
    }

    /** Removes a sound everywhere: library, pools, and alarms that played it (they switch to "All"). */
    fun delete(context: Context, sound: Sound) {
        if (sound.source == SoundSource.BUILTIN) return
        Store.update(context) { removeFromState(it, sound.id) }
        when (sound.source) {
            SoundSource.IMPORTED -> File(Store.soundsDir(context), sound.location).delete()
            SoundSource.LINKED -> try {
                context.contentResolver.releasePersistableUriPermission(sound.location.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            else -> {}
        }
    }

    fun removeFromState(st: AppState, soundId: String): AppState = st.copy(
        sounds = st.sounds.filter { it.id != soundId },
        pools = st.pools.map { p -> p.copy(entries = p.entries.filter { it.soundId != soundId }) },
        alarms = st.alarms.map { a ->
            if ((a.sound as? SoundChoice.One)?.soundId == soundId) a.copy(sound = SoundChoice.FromPool(Pools.ALL)) else a
        },
    )

    /**
     * Syncs the phone's own alarm and ringtone sounds into the library. Only sounds on the
     * phone's internal (system) volume count as built-in; ringtones the user downloaded live on
     * the external volume and are left out.
     *
     * Each sound's id comes from its file name, not Android's media-database number, because
     * that number can change after an OS update. Pools keep their system sounds that way.
     */
    fun refreshSystemSounds(context: Context) {
        val found = LinkedHashMap<String, Sound>()
        val base = MediaStore.Audio.Media.INTERNAL_CONTENT_URI
        try {
            context.contentResolver.query(
                base,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DISPLAY_NAME),
                "${MediaStore.Audio.Media.IS_ALARM} = 1 OR ${MediaStore.Audio.Media.IS_RINGTONE} = 1",
                null, MediaStore.Audio.Media.TITLE,
            )?.use { c ->
                while (c.moveToNext()) {
                    val fileName = c.getString(5) ?: c.getLong(0).toString()
                    val id = "sys-$fileName"
                    found[id] = Sound(
                        id = id, name = c.getString(1) ?: fileName, source = SoundSource.SYSTEM,
                        location = ContentUris.withAppendedId(base, c.getLong(0)).toString(),
                        durationMs = c.getLong(2), mimeType = c.getString(3) ?: "",
                        sizeBytes = c.getLong(4), playable = true, addedAt = 0,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "system sounds unavailable", e); return
        }
        if (found.isEmpty()) return  // query failed or phone has none: keep what we have
        Store.update(context) { st ->
            val existing = st.sounds.filter { it.source == SoundSource.SYSTEM }.associateBy { it.id }
            // Keep the user's settings (gain, renamed title) for sounds we already knew.
            val merged = found.values.map { f ->
                existing[f.id]?.copy(location = f.location, durationMs = f.durationMs, mimeType = f.mimeType, sizeBytes = f.sizeBytes) ?: f
            }
            var next = st.copy(sounds = st.sounds.filter { it.source != SoundSource.SYSTEM } + merged)
            for (gone in existing.keys - found.keys) next = removeFromState(next, gone)
            next
        }
    }
}

/** Where to read a sound's audio from. Returns null if it can't be opened right now. */
object SoundUris {
    fun uriFor(context: Context, sound: Sound): Uri? = when (sound.source) {
        SoundSource.BUILTIN -> "android.resource://${context.packageName}/${com.cornetum.loopalarm.data.BuiltinSounds.rawRes(sound.location)}".toUri()
        SoundSource.IMPORTED -> File(Store.soundsDir(context), sound.location).takeIf { it.canRead() }?.let { Uri.fromFile(it) }
        SoundSource.LINKED, SoundSource.SYSTEM -> {
            // Before the first unlock after a reboot, files outside the app can't be read.
            val uri = sound.location.toUri()
            try { context.contentResolver.openFileDescriptor(uri, "r")?.use { uri } } catch (e: Exception) { null }
        }
    }
}
