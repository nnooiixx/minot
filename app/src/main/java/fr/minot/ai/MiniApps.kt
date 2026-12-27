package fr.minot.ai

import fr.minot.memory.ChatMessage
import fr.minot.text.Block
import fr.minot.text.fold
import fr.minot.text.markdown

private val making = Regex("""\b(?:cree|creer|fais|faire|code|coder|developpe|programme|genere|construis|fabrique|invente|ecris|dessine|je (?:veux|voudrais))\b.{0,40}\b(?:mini[- ]?appli(?:cation)?s?|applis?|applications?|mini[- ]?jeux?|jeux?|page web|site web|minuteur|chronometre|calculatrice|convertisseur|quiz|animation)\b""")
private val change = Regex("""^(?:et )?(?:maintenant )?(?:tu peux |peux-tu )?(?:changer?|ajouter?|mets|mettre|modifier?|rends?|rendre|corriger?|enleve|enlever|retire|agrandi[srt]?|agrandir|reduis|remplacer?|ameliorer?|fais[- ](?:le|la|moi)|il faut|ca ne marche|le bouton|les boutons|plus (?:grand|petit|joli))\b""")
private val other = Regex("""\b(?:python|kotlin|java|c\+\+|rust|swift|php|liste|idees? de|explique|jeux? de mots|jeu de societe|programme de|recommande|conseille)\b""")

/** La demande appelle-t-elle une petite application à lancer dans la discussion ? */
internal fun wantsApp(input: String, last: ChatMessage?): Boolean {
    val text = input.fold()
    if (text.length > 1500) return false
    return making.containsMatchIn(text) && !other.containsMatchIn(text) || last?.fromUser == false && appIn(last.text) != null && change.containsMatchIn(text)
}
/** Code de l’application contenue dans une réponse, ou null. */
internal fun appIn(answer: String): String? = if ("```" !in answer) null else markdown(answer).filterIsInstance<Block.Code>().lastOrNull { it.runs() }?.text
internal fun Block.Code.runs() = !open && language.lowercase() in setOf("html", "htm", "xhtml", "") && Regex("(?i)<(?:!doctype html|html|body|script|button|canvas)").containsMatchIn(text)

internal const val APP_ORDER = "\n\n(Crée une mini-application : un seul bloc ```html autonome et complet, avec le CSS et le JavaScript dedans, sans image ni ressource externe. Fais-la pour un écran de téléphone : grands boutons, " +
    "texte en français, fond #FAFBF0, vert #55CE4E, encre #0E1A12. Code court, moins de 120 lignes. Après le bloc, une seule phrase d’explication.)"
/** Une application demande plus de place qu’une réponse. */
internal const val APP_TOKENS = 3000

/** Page isolée : la politique interdit tout accès au réseau, quoi que contienne le code. */
internal fun sealed(html: String): String {
    val guard = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; media-src data:; font-src data:; form-action 'none'; base-uri 'none'\">" +
        "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><meta charset=\"utf-8\">"
    // Placée avant tout le reste, elle s’applique au code entier.
    return "<!DOCTYPE html><html><head>$guard</head>" + html.replace(Regex("(?i)<!doctype[^>]*>"), "")
}
