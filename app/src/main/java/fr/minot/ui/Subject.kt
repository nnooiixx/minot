package fr.minot.ui

import fr.minot.memory.Kind
import fr.minot.text.fold
import fr.minot.web.Sky
import fr.minot.web.forecastFrom

/** Sujet d’un échange. Il choisit l’animation de la grenouille et le dessin de l’historique. */
enum class Subject(internal val mood: Mood?, internal val art: Sprite) {
    CODE(Mood.CODING, Sprite.CODE), WEATHER(Mood.CLOUDY, Sprite.SUNCLOUD), MATHS(Mood.COUNTING, Sprite.SLATE), COOKING(Mood.COOKING, Sprite.POT), MUSIC(Mood.MUSIC, Sprite.NOTE),
    TRAVEL(Mood.TRAVEL, Sprite.COMPASS), LANGUAGE(Mood.TRANSLATING, Sprite.BUBBLES), WRITING(Mood.WRITING, Sprite.WRITE), PHOTO(Mood.PHOTO, Sprite.PHOTO),
    PHONE(Mood.PHONING, Sprite.BELL), DOCUMENT(Mood.READING, Sprite.PAGE), WEB(null, Sprite.GLOBE), TALK(null, Sprite.LEAF)
}

private fun rx(words: String) = Regex("""(?<![\p{L}\d])(?:$words)(?![\p{L}\d])""")
// Les faux amis d’abord : un code postal n’est pas du code, un plan de travail n’est pas un voyage.
private val decoys = rx("""codes? (?:postal|postaux|promo|pin|barres?|civil|penal|du travail|de la route|wifi|wi-fi|secret|d'acces|vestimentaire)|(?:trou|perte|gain) de memoire""")
private val words = listOf(
    Subject.WEATHER to rx("""meteo|quel temps (?:fait|fera)[ -]?.*|previsions? meteo|va-t-il pleuvoir|pleuvoir|parapluie"""),
    Subject.LANGUAGE to rx("""tradui[st]?|traduire|traduction|(?:en|vers l'|de l')\s?(?:anglais|espagnol|allemand|italien|portugais|arabe|chinois|japonais|russe)|comment dit-on"""),
    Subject.CODE to rx("""code(?:s|r)?|coder|script|python|kotlin|java|javascript|typescript|html|css|sql|php|rust|c\+\+|bash|regex|json|algorithme|programm(?:er|ation)|bug|debugge?r?|git|mini-appli|page web|site web"""),
    Subject.COOKING to rx("""recettes?|cuisin(?:e|er|es)|cuire|cuisson|gateau|plat|dessert|ingredients?|crepes?|repas|menu de la semaine|four"""),
    Subject.MUSIC to rx("""musiques?|chansons?|playlist|album|paroles|concert|guitare|piano|spotify|deezer"""),
    Subject.MATHS to rx("""calcul(?:e|er|s)?|combien font|equations?|maths?|mathematiques?|pourcentages?|integrale|derivee|fractions?|statistiques?|probabilites?"""),
    Subject.TRAVEL to rx("""voyages?|vacances|week-end a|itineraire|vols?|avion|train pour|hotels?|visiter|valise|road ?trip|sejour|gare|emmene-moi"""),
    Subject.WRITING to rx("""redige[rz]?|ecri(?:s|re|vez)|reformule[rz]?|corrige[rz]?|e-?mail|mail|lettre|poeme|histoire|discours|resume[rz]?|article|cv|message pour"""),
    Subject.PHONE to rx("""rappelle-moi|reveille-moi|minuteur|alarme|allume|eteins|appelle|mets le son|agenda|ouvre|sms"""),
)

/** Sans indice clair, null : la grenouille garde alors son attitude habituelle. */
internal fun subjectOf(text: String): Subject? {
    if ("```" in text) return Subject.CODE
    val plain = text.take(600).replace('’', '\'').fold().replace(decoys, " ")
    if (Regex("""^[\s\d+*/x×÷().,^%=?-]{3,}$""").matches(plain) && plain.any { it in "+*/x×÷^%-" }) return Subject.MATHS
    // Le premier mot parlant l’emporte : « écris un script » parle d’abord de code, voir l’ordre à égalité.
    val found = words.mapNotNull { (subject, rule) -> rule.find(plain)?.let { subject to it.range.first } }
    if (found.isEmpty()) return null
    if (found.any { it.first == Subject.CODE } && found.all { it.first == Subject.CODE || it.first == Subject.WRITING }) return Subject.CODE
    return found.filter { it.first != Subject.WRITING }.minByOrNull { it.second }?.first ?: Subject.WRITING
}

/** Ce que la grenouille fait pour ce sujet, avec le vrai ciel quand il est connu. */
internal fun Sky.mood() = when (this) { Sky.CLEAR, Sky.FAIR -> Mood.SUNNY; Sky.CLOUDY, Sky.FOG -> Mood.CLOUDY; Sky.RAIN -> Mood.RAINY; Sky.SNOW -> Mood.SNOWY; Sky.STORM -> Mood.STORMY }
internal fun skyMood(card: String?): Mood? = card?.let(::forecastFrom)?.let { (if (it.focus == 0) it.sky else it.days[it.focus].sky).mood() }

/** Le code l’emporte dès qu’un bloc est en train de s’écrire, quelle que soit la question. */
internal fun writingMood(question: String, answer: String): Mood? {
    val fence = answer.lastIndexOf("```")
    if (fence >= 0 && answer.split("```").size % 2 == 0) return Mood.CODING
    return subjectOf(question)?.takeIf { it != Subject.WEATHER }?.mood
}

/** Dessin d’une discussion dans l’historique. */
internal fun ThreadData.subject(): Subject {
    val first = messages.firstOrNull { it.fromUser }
    return when {
        messages.any { it.card != null } -> Subject.WEATHER
        first?.files?.any { it.kind == Kind.IMAGE } == true -> Subject.PHOTO
        first?.files?.isNotEmpty() == true -> Subject.DOCUMENT
        else -> subjectOf(first?.text.orEmpty()) ?: if (messages.any { "```" in it.text }) Subject.CODE else if (messages.any { it.uses.isNotEmpty() }) Subject.PHONE else if (messages.any { it.web || it.quest }) Subject.WEB else Subject.TALK
    }
}

/** Attitude pendant un travail annoncé par l’application : le ciel, un service, une photo. */
internal fun workMood(work: String): Mood? = when { "le ciel" in work -> Mood.CLOUDY; "photo" in work -> Mood.PHOTO; "interroge" in work || "Groak ouvre" in work -> Mood.PHONING; else -> null }
