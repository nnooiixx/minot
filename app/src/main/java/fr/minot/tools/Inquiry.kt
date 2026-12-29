package fr.minot.tools

import fr.minot.place.Place
import fr.minot.text.fold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Question de Groak à l’utilisateur, avec des réponses à toucher. */
internal data class Inquiry(val text: String, val choices: List<String>)

private const val ASK = "QUESTION:"
/** Formulation mesurée avec Gemma 4 E4B, voir docs/ARCHITECTURE.md. */
internal const val INQUIRY = "Si la demande est trop vague pour bien répondre et que seul l’utilisateur connaît la réponse, pose d’abord une seule question avec des choix, uniquement par cette ligne :\n" +
    ASK + " ta question | choix court | choix court | choix court\nSinon réponds directement, sans question.\n"
internal const val MOMENT = "La ligne [Contexte] vient du téléphone : sers-t’en quand elle est utile, par exemple la ville pour un lieu proche, sans la répéter.\n"

private val mark = Regex("""^[\s*>`"«-]*QUESTION\s*[:：]\s*""")
/** Remplace la ligne de question par un texte lisible. [writing] : la suite arrive encore, un début de repère reste caché. */
internal fun inquiry(answer: String, writing: Boolean = false): Inquiry {
    val whole = answer.trimEnd()
    val cut = whole.lastIndexOf('\n') + 1
    val line = whole.substring(cut)
    if (whole.substring(0, cut).split("```").size % 2 == 0) return Inquiry(answer, emptyList())
    val found = mark.find(line)
    if (found == null) {
        val start = line.trimStart(' ', '*', '>', '`', '"', '«', '-')
        return if (writing && start.isNotEmpty() && ASK.startsWith(start)) Inquiry(whole.substring(0, cut).trimEnd(), emptyList()) else Inquiry(answer, emptyList())
    }
    val parts = line.substring(found.range.last + 1).split('|').map { it.trim(' ', '*', '`', '"', '»', '.') }.filter { it.isNotEmpty() }
    var ask = parts.firstOrNull() ?: return Inquiry(whole.substring(0, cut).trimEnd(), emptyList())
    val rest = parts.drop(1).toMutableList()
    // « Tu préfères : plage | montagne » : le premier choix est resté collé à la question.
    if (rest.isNotEmpty() && '?' !in ask) ask.lastIndexOf(':').takeIf { it > 0 && ask.length - it < 40 }?.let { at -> ask.substring(at + 1).trim().takeIf { it.isNotEmpty() }?.let { rest.add(0, it) }; ask = ask.substring(0, at).trim() + " ?" }
    val choices = if (writing) emptyList() else rest.map { it.trimEnd('?', ' ').replaceFirstChar(Char::uppercase) }.filter { it.length in 1..60 }.distinct().take(5)
    return Inquiry((whole.substring(0, cut).trimEnd() + "\n\n" + ask.replaceFirstChar(Char::uppercase)).trim(), choices.takeIf { it.size > 1 }.orEmpty())
}

private val around = Regex("""(?:pres|autour) (?:de|d') ?(?:moi|ici|nous|chez moi)|(?:a|en) (?:cote|proximite)(?! d)|dans (?:le|mon) (?:coin|quartier|secteur)|aux? alentours|(?:le|la|les) plus proches?|(?:ma|cette) ville|\bpar ici\b""")
private val self = Regex("""\bou (?:suis-je|est-ce que je suis|je suis)\b|\bje suis (?:ou|dans quelle)\b|\bma (?:position|localisation)\b""")
/** La réponse dépend de l’endroit où se trouve l’utilisateur. */
internal fun needsPlace(text: String): Boolean = text.length < 400 && text.fold().replace('’', '\'').let { around.containsMatchIn(it) || self.containsMatchIn(it) }
private val clock = Regex("""\b(?:heures?|maintenant|aujourd'hui|ce (?:soir|matin|midi)|cette (?:nuit|semaine)|cet apres-midi|demain|hier|tard|tot|quel jour|combien de (?:temps|jours)|depuis|bientot)\b""")
private val copied = Regex("""presse[- ]papiers?|\bce que (?:je viens de|j'ai) copi|(?:texte|message|lien|passage) (?:que (?:je viens de|j'ai) copi|copie\b)""")
/** « Traduis ce que je viens de copier » : le texte est donné au modèle, quel qu’il soit. */
internal fun needsClipboard(text: String): Boolean = text.length < 300 && copied.containsMatchIn(text.fold().replace('’', '\''))

/** Heure et ville, ajoutées à la question et jamais aux consignes : en changer ferait tout relire au modèle. [always] : le modèle sait ignorer ce qui ne sert pas. */
internal fun momentLine(question: String, place: Place?, always: Boolean, now: Date = Date()): String {
    val near = needsPlace(question)
    if (!always && !near && !clock.containsMatchIn(question.fold().replace('’', '\''))) return ""
    return "[Contexte : " + SimpleDateFormat("EEEE d MMMM yyyy, H 'h' mm", Locale.FRANCE).format(now) + (place?.takeIf { always || near }?.let { ", à " + it.label } ?: "") + "]\n"
}
