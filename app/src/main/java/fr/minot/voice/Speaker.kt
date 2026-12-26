package fr.minot.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

data class VoiceChoice(val id: String, val label: String)

/** Volume du son synthétisé, par tranches de 40 ms, pour animer la bouche au bon moment. */
class Envelope(private val rate: Int, private val format: Int, private val channels: Int) {
    private val levels = ArrayList<Float>()
    private var sum = 0.0
    private var count = 0
    private val step = (rate * channels / 25).coerceAtLeast(1)

    @Synchronized fun add(bytes: ByteArray) {
        fun put(value: Double) {
            sum += value * value
            if (++count == step) { levels += sqrt(sum / count).toFloat(); sum = 0.0; count = 0 }
        }
        when (format) {
            AudioFormat.ENCODING_PCM_16BIT -> for (i in 0 until bytes.size - 1 step 2) put(((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 255)) / 32768.0)
            AudioFormat.ENCODING_PCM_8BIT -> bytes.forEach { put(((it.toInt() and 255) - 128) / 128.0) }
            AudioFormat.ENCODING_PCM_FLOAT -> java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer().let { while (it.hasRemaining()) put(it.get().toDouble()) }
        }
    }
    /** null si l’instant dépasse le son connu. */
    @Synchronized fun at(ms: Long): Float? = levels.getOrNull((ms / 40).toInt())?.let { (it * 6f).coerceIn(0f, 1f) }
}

/** Synthèse vocale d’Android, avec les seules voix françaises installées et hors ligne. */
class Speaker(private val context: Context) {
    private var engine: TextToSpeech? = null
    private var ready = CompletableDeferred<Boolean>()
    private val serial = AtomicLong()
    private val envelopes = ConcurrentHashMap<String, Envelope>()
    private val queue = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var current: Pair<String, Long>? = null
    private val mutable = MutableStateFlow(false)
    /** Vrai tant qu’une phrase est lue ou attend de l’être. */
    val speaking = mutable.asStateFlow()

    suspend fun open(): Boolean {
        if (engine == null) {
            ready = CompletableDeferred()
            val signal = ready
            engine = TextToSpeech(context.applicationContext) { signal.complete(it == TextToSpeech.SUCCESS) }
        }
        if (withTimeoutOrNull(8000) { ready.await() } != true) { close(); return false }
        engine?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT.takeIf { android.os.Build.VERSION.SDK_INT >= 26 } ?: AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        engine?.setOnUtteranceProgressListener(progress)
        return true
    }

    fun voices(): List<VoiceChoice> = installed().sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.locale.country != "FR" }.thenBy { it.name })
        .mapIndexed { index, voice ->
            val place = voice.locale.getDisplayCountry(Locale.FRANCE).ifBlank { "Français" }
            VoiceChoice(voice.name, "Voix ${index + 1} · $place" + if (voice.quality >= Voice.QUALITY_HIGH) " · Haute qualité" else "")
        }
    private fun installed(): List<Voice> = runCatching { engine?.voices }.getOrNull().orEmpty()
        .filter { it.locale.language in setOf("fr", "fra") && !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }

    /** Faux si aucune voix française hors ligne n’est installée. */
    fun choose(id: String?, rate: Float): Boolean {
        val all = installed()
        val voice = all.firstOrNull { it.name == id } ?: all.maxByOrNull { it.quality * 2 + if (it.locale.country == "FR") 1 else 0 } ?: return false
        engine?.setSpeechRate(rate.coerceIn(.6f, 1.8f))
        return engine?.setVoice(voice) == TextToSpeech.SUCCESS
    }

    fun say(text: String) {
        val tts = engine ?: return
        val id = "minot-${serial.incrementAndGet()}"
        queue += id
        mutable.value = true
        if (tts.speak(text.take(3500), TextToSpeech.QUEUE_ADD, Bundle(), id) != TextToSpeech.SUCCESS) done(id)
    }
    fun stop() {
        queue.clear()
        envelopes.clear()
        current = null
        runCatching { engine?.stop() }
        mutable.value = false
    }
    fun close() {
        stop()
        runCatching { engine?.shutdown() }
        engine = null
    }

    /** Ouverture de la bouche à cet instant, entre 0 et 1. */
    fun mouth(): Float {
        val (id, start) = current ?: return 0f
        val elapsed = SystemClock.elapsedRealtime() - start
        // Un moteur qui ne transmet pas son audio garde un mouvement régulier.
        return envelopes[id]?.at(elapsed) ?: if (envelopes.containsKey(id)) 0f else if (elapsed / 130 % 2 == 0L) .7f else .15f
    }

    private fun done(id: String?) {
        if (id == null) return
        queue -= id
        envelopes -= id
        if (current?.first == id) current = null
        if (queue.isEmpty()) mutable.value = false
    }
    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) { if (id != null && id in queue) current = id to SystemClock.elapsedRealtime() }
        override fun onDone(id: String?) = done(id)
        @Deprecated("Remplacé par la version avec code d’erreur") override fun onError(id: String?) = done(id)
        override fun onError(id: String?, code: Int) = done(id)
        override fun onStop(id: String?, interrupted: Boolean) = done(id)
        override fun onBeginSynthesis(id: String?, rate: Int, format: Int, channels: Int) { if (id != null && id in queue) envelopes[id] = Envelope(rate, format, channels) }
        override fun onAudioAvailable(id: String?, audio: ByteArray?) { if (id != null && audio != null) envelopes[id]?.add(audio) }
    }
}
