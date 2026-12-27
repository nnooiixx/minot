package fr.minot.live

import fr.minot.ui.ChatUiState
import fr.minot.ui.Mood
import fr.minot.ui.subjectOf
import fr.minot.ui.workMood
import fr.minot.ui.writingMood
import fr.minot.voice.plainText

/** Étapes d’une réponse, dans l’ordre des segments de la notification. [chip] tient dans la pastille de la barre d’état. */
enum class Stage(val chip: String, internal val mood: Mood) {
    WAKE("Réveil", Mood.SLEEPY), SEARCH("Cherche", Mood.SEARCHING), READ("Lit", Mood.READING), THINK("Pense", Mood.THINKING), WRITE("Écrit", Mood.SPEAKING)
}

/** [percent] : avancement réel de l’étape, ou null s’il est inconnu. */
data class LiveStatus(val stage: Stage, val title: String, val text: String, val percent: Int? = null, val chip: String = stage.chip, internal val mood: Mood = stage.mood) {
    /** Position sur la barre entière, de 0 à 500. */
    val position get() = stage.ordinal * 100 + (percent ?: 50).coerceIn(4, 100)
}

/** Ce que Groak fait à cet instant. D’une discussion privée, seule l’étape est donnée. */
internal fun liveStatus(s: ChatUiState): LiveStatus? {
    if (!s.busy) return null
    val hidden = s.current.private
    val last = s.current.messages.lastOrNull()
    val question = last?.takeIf { it.fromUser }?.text ?: s.current.messages.getOrNull(s.current.messages.size - 2)?.text.orEmpty()
    fun of(stage: Stage, title: String, text: String, percent: Int? = null, chip: String = stage.chip) = LiveStatus(stage, title, if (hidden) "Discussion privée" else text.replace(Regex("\\s+"), " ").trim().take(180), percent, chip,
        // D’une discussion privée, l’image ne dit rien du sujet non plus.
        if (hidden) stage.mood else when (stage) { Stage.WRITE -> writingMood(question, last?.text.orEmpty()); Stage.THINK -> subjectOf(question)?.mood; Stage.SEARCH, Stage.READ -> workMood(s.webStatus.orEmpty()); else -> null } ?: stage.mood)
    val work = s.webStatus.orEmpty()
    return when {
        s.gate != null -> of(Stage.WAKE, "Groak attend ton accord", s.gate.title, chip = "Accord ?")
        last != null && !last.fromUser -> {
            val words = last.text.split(Regex("\\s+")).count { it.isNotBlank() }
            // La fin du texte : on suit l’écriture en direct.
            val text = plainText(last.text).replace(Regex("\\s+"), " ").trim()
            of(Stage.WRITE, "Groak t’écrit · $words mot${if (words > 1) "s" else ""}", if (text.length > 110) "…" + text.takeLast(110).substringAfter(' ') else text, (words / 4).coerceIn(5, 95))
        }
        s.steps.isNotEmpty() -> {
            val done = s.steps.count { it.done }
            val current = s.steps.firstOrNull { !it.done }?.label.orEmpty()
            val total = s.steps.size - 1
            if (total in 1..done) of(Stage.THINK, "Groak rédige ton rapport", "${s.steps.sumOf { it.pages }} pages lues · $question")
            else of(Stage.SEARCH, "Groak mène l’enquête", if (total < 1) question else "« $current »", if (total < 1) 5 else done * 100 / total, if (total < 1) Stage.SEARCH.chip else "${done + 1}/$total")
        }
        s.loading && work.isEmpty() -> of(Stage.WAKE, "Groak se réveille", if (s.checking) "Premier chargement : test de précision du GPU" else question)
        work.startsWith("Groak réfléchit") -> of(Stage.THINK, "Groak réfléchit", work.substringAfter("… ", "") + " · " + question)
        work.startsWith("Groak lit…") -> Regex("(\\d+) %").find(work)?.groupValues?.get(1)?.toInt().let { of(Stage.READ, "Groak lit", work.substringAfter("… "), it, if (it == null) Stage.READ.chip else "$it %") }
        "Lecture" in work || "lit les pages" in work || "photo" in work || "document" in work -> of(Stage.READ, if ("photo" in work) "Groak regarde la photo" else "Groak lit", work)
        "interroge" in work || "Groak ouvre" in work -> of(Stage.SEARCH, work.trimEnd('…'), question)
        work.isNotEmpty() -> of(Stage.SEARCH, "Groak cherche", work)
        else -> of(Stage.THINK, "Groak réfléchit", question)
    }
}
