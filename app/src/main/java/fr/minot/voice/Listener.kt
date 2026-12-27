package fr.minot.voice

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Un vingtième de seconde de son, en 16 kHz mono. */
class Frame(val samples: FloatArray, val level: Float = rms(samples))

internal fun rms(samples: FloatArray): Float {
    if (samples.isEmpty()) return 0f
    var sum = 0.0
    for (value in samples) sum += value * value
    return sqrt(sum / samples.size).toFloat()
}

/** Tampon qui grandit sans créer un objet par échantillon. */
class FloatStore(private val limit: Int) {
    private var data = FloatArray(16_000)
    var size = 0
        private set
    var peak = 0f
        private set
    val full get() = size >= limit
    fun add(samples: FloatArray) {
        val count = minOf(samples.size, limit - size)
        if (size + count > data.size) data = data.copyOf(minOf(limit, max(data.size * 2, size + count)))
        for (i in 0 until count) { data[size + i] = samples[i]; peak = max(peak, abs(samples[i])) }
        size += count
    }
    fun toArray(): FloatArray = data.copyOf(size)
    fun clear() { size = 0; peak = 0f }
}

/**
 * Repère le début et la fin d’une phrase à partir du volume, en s’adaptant au bruit ambiant.
 * En mode strict (Minot parle), il faut une voix plus forte et plus longue pour l’interrompre.
 */
class Listener(
    private val silenceMs: Int = 750,
    private val frameMs: Int = 20,
    private val maxSeconds: Int = 28,
) {
    private val before = ArrayDeque<FloatArray>()
    private val speech = FloatStore(maxSeconds * 16_000)
    private var noise = .004f
    private var loud = 0
    private var quiet = 0
    var talking = false
        private set

    /** Renvoie l’enregistrement complet lorsque la phrase est terminée. */
    fun push(frame: Frame, strict: Boolean = false): FloatArray? {
        val threshold = if (strict) max(.035f, noise * 5f) else max(.009f, noise * 2.8f)
        val voiced = frame.level > threshold
        if (!talking) {
            before.addLast(frame.samples)
            while (before.size > PRE_ROLL_MS / frameMs) before.removeFirst()
            // Le bruit de fond monte lentement et redescend vite. Une voix franche ne doit pas relever son propre seuil.
            noise += (frame.level.coerceAtMost(.08f) - noise) * if (frame.level < noise) .12f else if (strict && !voiced) .06f else .012f
            loud = if (voiced) loud + 1 else max(0, loud - 1)
            if (loud < (if (strict) 260 else 100) / frameMs) return null
            talking = true
            quiet = 0
            before.forEach(speech::add)
            before.clear()
            return null
        }
        speech.add(frame.samples)
        // Un seuil de fin plus bas évite de couper les fins de mots.
        quiet = if (frame.level > max(.007f, noise * 2f)) 0 else quiet + 1
        if (quiet * frameMs < silenceMs && !speech.full) return null
        return speech.toArray().also { reset() }
    }

    /** Termine la phrase en cours sans attendre le silence. */
    fun flush(): FloatArray? = if (talking) speech.toArray().also { reset() } else null

    fun reset() {
        talking = false
        loud = 0
        quiet = 0
        speech.clear()
        before.clear()
    }
    private companion object { const val PRE_ROLL_MS = 400 }
}
