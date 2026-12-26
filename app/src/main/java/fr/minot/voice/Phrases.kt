package fr.minot.voice

import fr.minot.text.fold

private val end = Regex("""[.!?…]+["»)]*(?=\s)|:(?=\s*\n)|\n""")
private val short = Regex("""(?i)(?:^|\s)(?:m|mm|mme|mlle|dr|st|ste|ex|p|n|art|av|env|vol|fig|cf|\d{1,3})\.$""")

/** Découpe la réponse en phrases dès qu’elles sont complètes : la voix démarre avant la fin de la génération. */
class Phrases {
    private val pending = StringBuilder()
    private var code = false

    fun add(chunk: String): List<String> {
        pending.append(chunk)
        val out = mutableListOf<String>()
        var from = 0
        while (true) {
            val match = end.find(pending, from) ?: break
            val stop = match.range.last + 1
            val raw = pending.substring(0, stop)
            if (match.value != "\n" && (short.containsMatchIn(raw) || raw.length < 6)) { from = stop; continue }
            pending.delete(0, stop)
            from = 0
            speakable(raw)?.let(out::add)
        }
        // Une phrase interminable est coupée à une virgule.
        if (pending.length > 220) {
            val comma = pending.lastIndexOf(", ")
            if (comma > 60) { speakable(pending.substring(0, comma + 1))?.let(out::add); pending.delete(0, comma + 1) }
        }
        return out
    }
    fun finish(): List<String> = listOfNotNull(speakable(pending.toString())).also { pending.clear(); code = false }

    private fun speakable(raw: String): String? {
        val line = raw.trim()
        if (line.startsWith("```")) {
            code = !code
            return if (code) "Le code est affiché à l’écran." else null
        }
        if (code || line.matches(Regex("""[|:\-\s*_#>]*"""))) return null
        return spokenText(line).takeIf { it.any(Char::isLetterOrDigit) }
    }
}

/** Retire ce qui ne se prononce pas : mise en forme, adresses, numéros de source. */
internal fun spokenText(text: String): String = text
    .replace(Regex("""!?\[([^\]]+)]\([^)]*\)"""), "$1")
    .replace(Regex("""\[\d+](?:\[\d+])*"""), "")
    .replace(Regex("""https?://\S+"""), "le lien affiché")
    .replace(Regex("""^\s*(?:#{1,6}|>|[-*•+]|\d+[.)])\s+"""), "")
    .replace(Regex("""[*_`~|#]+"""), " ")
    .replace(Regex("""[\p{So}\uFE0F\u200D]"""), "")
    .replace(Regex("""\s+"""), " ").replace(Regex(""" ([.,])"""), "$1").trim()

internal enum class Command { STOP, HANG_UP }
internal fun command(text: String): Command? {
    val words = text.fold().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim().removePrefix("minot ").removeSuffix(" minot")
    return when (words) {
        "stop", "arrete", "arrete toi", "tais toi", "chut", "silence", "ca suffit", "attends" -> Command.STOP
        "au revoir", "raccroche", "fin de l appel", "a plus", "a bientot", "bonne nuit", "merci au revoir" -> Command.HANG_UP
        else -> null
    }
}
/** Oui, non, ou null si la réponse n’est pas claire. */
internal fun consent(text: String): Boolean? {
    val words = text.fold().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
    if (words.size > 6 || words.isEmpty()) return null
    if (words.any { it in setOf("non", "pas", "jamais", "inutile") }) return false
    if (words.any { it in setOf("oui", "ouais", "ok", "accord", "vas", "volontiers", "cherche", "yes", "bien") }) return true
    return null
}
