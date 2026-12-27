package fr.minot.voice

import fr.minot.text.fold

/** Mesures de la dernière conversation vocale, gardées en mémoire vive et jointes au rapport si tu le partages. */
class CallStats {
    @Volatile var turns = 0
    @Volatile var transcribe = 0L
    @Volatile var firstSound = 0L
    @Volatile var interruptions = 0
    @Volatile var echoes = 0
    fun reset() { turns = 0; transcribe = 0; firstSound = 0; interruptions = 0; echoes = 0 }
    override fun toString() = if (turns == 0) "aucune" else
        "$turns tour(s), transcription ${transcribe / turns} ms, premier son ${firstSound / turns} ms, $interruptions interruption(s), $echoes écho(s)"
}

/** Vrai si le micro a surtout capté la voix de Groak. */
internal fun echo(heard: String, said: String): Boolean {
    fun words(text: String) = Regex("[a-z0-9]{2,}").findAll(text.fold()).map { it.value }.toList()
    val mine = words(said).toSet()
    val caught = words(heard)
    return caught.size >= 2 && caught.count { it in mine } * 10 >= caught.size * 7
}
