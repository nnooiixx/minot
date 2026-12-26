package fr.minot.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread
import kotlin.math.max

class WavRecorder(private val context: Context) {
    private val lock = Any()
    private var session: Session? = null

    fun start(file: File) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("Permission RECORD_AUDIO refusée")
        }
        synchronized(lock) {
            check(session == null) { "Un enregistrement est déjà en cours" }
        }
        val minimum = AudioRecord.getMinBufferSize(
            WavHeader.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        require(minimum > 0) { "Format audio non supporté" }
        val bufferSize = max(minimum * 2, 3_200)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            WavHeader.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Micro indisponible" }
        file.parentFile?.mkdirs()
        WavHeader.write(file, 0)
        val newSession = Session(recorder, file, bufferSize)
        synchronized(lock) {
            if (session != null) {
                recorder.release()
                throw IllegalStateException("Un enregistrement est déjà en cours")
            }
            session = newSession
        }
        try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            newSession.start()
        } catch (error: Throwable) {
            synchronized(lock) {
                session = null
            }
            newSession.closeAfterFailedStart()
            throw error
        }
    }

    fun stop(): File {
        val current = synchronized(lock) {
            val value = session
            session = null
            value
        } ?: throw IllegalStateException("Aucun enregistrement en cours")
        current.finish()
        return current.file
    }

    private class Session(
        private val recorder: AudioRecord,
        val file: File,
        private val bufferSize: Int,
    ) {
        @Volatile
        private var running = true

        @Volatile
        private var failure: Throwable? = null

        private var worker: Thread? = null
        private var dataSize = 0L

        fun start() {
            worker = thread(name = "MinotAudioRecord") { record() }
        }

        fun finish() {
            running = false
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: IllegalStateException) {
            }
            worker?.join()
            recorder.release()
            failure?.let { throw it }
            if (dataSize <= 0) {
                file.delete()
                throw IllegalStateException("Aucun audio capturé")
            }
        }

        fun closeAfterFailedStart() {
            running = false
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: IllegalStateException) {
            }
            recorder.release()
            file.delete()
        }

        private fun record() {
            try {
                FileOutputStream(file, true).use { output ->
                    val buffer = ByteArray(bufferSize)
                    while (running) {
                        val count = recorder.read(buffer, 0, buffer.size)
                        if (count > 0) {
                            output.write(buffer, 0, count)
                            dataSize += count
                        } else if (count < 0) {
                            if (running) {
                                throw IllegalStateException("Erreur AudioRecord: $count")
                            }
                            break
                        }
                    }
                }
                WavHeader.write(file, dataSize)
            } catch (error: Throwable) {
                failure = error
            }
        }
    }
}
