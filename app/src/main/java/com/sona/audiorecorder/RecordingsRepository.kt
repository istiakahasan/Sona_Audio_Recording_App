package com.sona.audiorecorder

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore

data class RecordingFile(
    val name: String,
    val uri: Uri?,          // null on Android 8-9 (plain file in app storage, no shareable URI)
    val path: String?,      // only for the pre-Android-10 case
    val sizeBytes: Long,
    val dateMs: Long,
) {
    /** Files created from the in-call button: microphone only, NOT a two-sided call recording. */
    val isCallMicOnly: Boolean get() = name.startsWith("call_mic_only_")

    /** Exact for our 44.1 kHz / mono / 16-bit WAV files (44-byte header). */
    val durationMs: Long get() = ((sizeBytes - 44).coerceAtLeast(0) * 1000) / (44_100 * 2)
}

/** Lists the recordings this app wrote (Music/RecordingApp). Call off the main thread. */
object RecordingsRepository {

    fun load(ctx: Context): List<RecordingFile> {
        val out = mutableListOf<RecordingFile>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_ADDED,
            )
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("Music/RecordingApp/%"),
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out += RecordingFile(
                        name = c.getString(1),
                        uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)),
                        path = null,
                        sizeBytes = c.getLong(2),
                        dateMs = c.getLong(3) * 1000,
                    )
                }
            }
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: ctx.filesDir
            dir.listFiles { f -> f.extension == "wav" }
                ?.sortedByDescending { it.lastModified() }
                ?.forEach { out += RecordingFile(it.name, null, it.absolutePath, it.length(), it.lastModified()) }
        }
        return out
    }
}
