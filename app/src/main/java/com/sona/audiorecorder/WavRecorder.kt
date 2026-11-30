package com.sona.audiorecorder

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Captures raw PCM with [AudioRecord] on a dedicated background thread and writes a playable .wav
 * into [output] (a MediaStore entry on Android 10+, a plain file on older versions).
 * The descriptor is closed by the recorder when recording ends.
 *
 * Callers MUST hold RECORD_AUDIO before calling [start].
 */
class WavRecorder(private val output: ParcelFileDescriptor) {

    companion object {
        private const val SAMPLE_RATE = 44_100 // Guaranteed to work on all devices.
        private const val CHANNELS = 1         // Mono keeps files small; fine for voice.
        private const val BITS_PER_SAMPLE = 16
        private const val WAV_HEADER_SIZE = 44
    }

    @Volatile private var recording = false
    private var audioRecord: AudioRecord? = null
    private var thread: Thread? = null

    val isRecording: Boolean get() = recording

    @SuppressLint("MissingPermission") // Permission is verified by the caller before start().
    @Synchronized
    fun start() {
        if (recording) return

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBuffer > 0) { "AudioRecord not supported on this device" }
        // A larger buffer than the minimum avoids overruns if the writer thread is briefly delayed.
        val bufferSize = minBuffer * 2

        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord failed to initialize (mic busy or permission missing)")
        }

        audioRecord = record
        recording = true
        record.startRecording()

        // Blocking read() loop must never run on the main thread.
        thread = Thread({ writeLoop(record, bufferSize) }, "WavRecorder-Thread").also { it.start() }
    }

    @Synchronized
    fun stop() {
        if (!recording) return
        recording = false // Signals the loop to exit.
        thread?.join() // Wait so the header is finalized before the caller continues.
        thread = null
        audioRecord = null
    }

    private fun writeLoop(record: AudioRecord, bufferSize: Int) {
        val buffer = ByteArray(bufferSize)
        var totalBytes = 0L
        try {
            // A FileChannel on the descriptor lets us seek back and rewrite the header,
            // which a plain MediaStore OutputStream would not allow.
            FileOutputStream(output.fileDescriptor).channel.use { ch ->
                ch.truncate(0)
                // Placeholder header: sizes are unknown until recording ends.
                ch.write(ByteBuffer.wrap(ByteArray(WAV_HEADER_SIZE)))

                while (recording) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        ch.write(ByteBuffer.wrap(buffer, 0, read))
                        totalBytes += read
                    } else if (read < 0) {
                        break // Error (e.g. ERROR_DEAD_OBJECT): stop and keep what we have.
                    }
                }

                // Now the data length is known: go back and write the real header.
                ch.position(0)
                ch.write(ByteBuffer.wrap(buildWavHeader(totalBytes)))
            }
        } catch (e: IOException) {
            e.printStackTrace()
        } finally {
            recording = false
            try { record.stop() } catch (_: IllegalStateException) {}
            record.release()
            try { output.close() } catch (_: IOException) {}
        }
    }

    /** Standard 44-byte RIFF/WAVE header for 16-bit PCM, little-endian. */
    private fun buildWavHeader(dataLen: Long): ByteArray {
        val byteRate = SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8
        val blockAlign = CHANNELS * BITS_PER_SAMPLE / 8
        val riffSize = dataLen + 36

        val h = ByteArray(WAV_HEADER_SIZE)
        fun putStr(off: Int, s: String) = s.forEachIndexed { i, c -> h[off + i] = c.code.toByte() }
        fun putInt(off: Int, v: Long) { for (i in 0..3) h[off + i] = ((v shr (8 * i)) and 0xFF).toByte() }
        fun putShort(off: Int, v: Int) { h[off] = (v and 0xFF).toByte(); h[off + 1] = ((v shr 8) and 0xFF).toByte() }

        putStr(0, "RIFF"); putInt(4, riffSize); putStr(8, "WAVE")
        putStr(12, "fmt "); putInt(16, 16)           // fmt chunk size
        putShort(20, 1)                               // PCM
        putShort(22, CHANNELS)
        putInt(24, SAMPLE_RATE.toLong())
        putInt(28, byteRate.toLong())
        putShort(32, blockAlign)
        putShort(34, BITS_PER_SAMPLE)
        putStr(36, "data"); putInt(40, dataLen)
        return h
    }
}
