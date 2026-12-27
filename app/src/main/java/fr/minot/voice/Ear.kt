package fr.minot.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Micro ouvert seulement pendant la collecte du flux. */
class Ear(private val context: Context) {
    /** [call] active l’annulation d’écho, pour ne pas confondre la voix de Groak avec la tienne. */
    @SuppressLint("MissingPermission")
    fun frames(call: Boolean): Flow<Frame> = flow {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw SecurityException("Autorise le micro dans les réglages Android.")
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0) { "Format audio non pris en charge." }
        val recorder = AudioRecord(if (call) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, RATE))
        val effects = mutableListOf<android.media.audiofx.AudioEffect>()
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Micro indisponible." }
            if (call) {
                val session = recorder.audioSessionId
                if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(session) }.getOrNull()?.let(effects::add)
                if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(session) }.getOrNull()?.let(effects::add)
                if (AutomaticGainControl.isAvailable()) runCatching { AutomaticGainControl.create(session) }.getOrNull()?.let(effects::add)
                effects.forEach { runCatching { it.enabled = true } }
            }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Le micro est utilisé par une autre application." }
            val buffer = ShortArray(FRAME)
            while (true) {
                currentCoroutineContext().ensureActive()
                var filled = 0
                while (filled < FRAME) {
                    val count = recorder.read(buffer, filled, FRAME - filled)
                    check(count > 0) { "Le micro s’est arrêté." }
                    filled += count
                }
                emit(Frame(FloatArray(FRAME) { buffer[it] / 32768f }))
            }
        } finally {
            effects.forEach { runCatching { it.release() } }
            runCatching { recorder.stop() }
            recorder.release()
        }
    }.buffer(250).flowOn(Dispatchers.IO)

    companion object {
        const val RATE = 16_000
        const val FRAME = RATE / 50
    }
}
