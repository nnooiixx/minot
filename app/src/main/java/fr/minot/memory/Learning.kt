package fr.minot.memory

import fr.minot.text.fold

/** Consignes du modèle qui apprend à connaître l’utilisateur. Formulation mesurée, voir docs/ARCHITECTURE.md. */
internal const val LEARN = "Tu tiens la fiche de l’utilisateur. Lis ses messages un par un et relève tout ce qu’il dit de durable sur lui-même, même au détour d’une demande : " +
    "prénom, ville, métier, études, famille, animaux, matériel, projets, régime et goûts, habitudes, façon dont il veut qu’on lui réponde.\n" +
    "Un fait par ligne, au format « Catégorie : fait court ». Six lignes au plus, sans répéter ce qui est déjà noté. Si un fait déjà noté a changé, écris la nouvelle valeur. Un changement à venir est un projet.\n" +
    "Ignore les demandes ponctuelles, les textes à traduire ou à corriger, la fiction, la santé, la religion, la politique, la sexualité, l’argent, les mots de passe et les numéros. N’invente et ne déduis rien.\n" +
    "S’il n’y a rien de durable, réponds uniquement : RIEN"

private val personal = Regex("""\b(?:je|moi|mon|ma|mes|nous|notre|nos|reponds|tutoie|i|my)\b|\bj'""")
private val made = Regex("""(?i)^(?:peux-tu |tu peux )?(?:m')?(?:[ée]cri[srt]e?|r[ée]dige[rz]?|invente[rz]?|imagine[rz]?|raconte[rz]?|joue)\b""")
private val lent = Regex("""(?i)^(?:peux-tu |tu peux )?(?:me )?(?:traduis|traduire|corrige[rz]?|reformule[rz]?|r[ée]sume[rz]?|am[ée]liore[rz]?|analyse[rz]?|explique[rz]?)\b""")
/** Ce que l’utilisateur dit en son nom : ni fiction, ni texte confié pour être traduit ou corrigé, ni citation. */
internal fun ownWords(text: String): String = if (made.containsMatchIn(text.trim())) "" else
    (if (lent.containsMatchIn(text.trim())) text.substringBefore(':').substringBefore('\n') else text).replace(Regex("(?s)«.*?»|\"[^\"]*\"|```.*?(?:```|$)"), " ").replace(Regex("\\s+"), " ").trim()
/** Un message où l’utilisateur parle peut-être de lui. Les autres ne réveillent pas le modèle. */
internal fun mayTell(text: String): Boolean = personal.containsMatchIn(text.fold().replace('’', '\''))

/** Seuls les messages de l’utilisateur sont lus : ni pages Web, ni documents, ni réponses. Null s’il n’y a rien à apprendre. */
internal fun learnPrompt(thread: ThreadData, known: List<Fact>, room: Int): Pair<String, Long>? {
    val fresh = thread.messages.filter { it.fromUser && it.id > thread.learned && it.uses.none { u -> u.private } }.map { ownWords(it.text) }.filter { mayTell(it) && !secret.containsMatchIn(it.fold()) }
    var left = room
    val lines = fresh.asReversed().map { it.take(400) }.takeWhile { left -= it.length + 3; left >= 0 }.asReversed()
    if (lines.isEmpty()) return null
    var notes = room / 2
    val old = known.asReversed().takeWhile { notes -= it.text.length + 3; notes >= 0 }.asReversed()
    return (if (old.isEmpty()) "" else "Déjà noté :\n" + old.joinToString("\n") { "- " + it.text } + "\n\n") +
        "Messages de l’utilisateur :\n" + lines.joinToString("\n") { "- $it" } to thread.messages.last().id
}

private val secret = Regex("""mot de passe|password|code (?:pin|secret|wifi|d'acces)|iban|carte bancaire|numero de|\d{5,}|@|https?:|non (?:mention|specif|precis|indiqu|renseign)|cancer|maladi|depress|diabet|vih|sida|enceinte|traitement|medicament|psy|handicap|suicid|musulman|chretien|catholi|juif|juive|athee|religi|gay|lesbien|homosexuel|bisexuel|vote|politi|syndica|salaire|dette|credit|euros?\b|€""")
/** Catégories qui n’ont qu’une valeur : la nouvelle remplace l’ancienne. */
private val single = setOf("prenom", "ville", "metier", "age", "etudes", "reponses")
private val names = mapOf("nom" to "Prénom", "lieu" to "Ville", "residence" to "Ville", "lieu de residence" to "Ville", "habitation" to "Ville", "profession" to "Métier", "travail" to "Métier", "emploi" to "Métier", "animal" to "Animaux", "projet" to "Projets", "gout" to "Goûts", "habitude" to "Habitudes", "regime" to "Régime")
internal fun subject(text: String): String = text.substringBefore(':', "").trim().fold()
private fun stems(text: String) = Regex("[a-z0-9]{3,}").findAll(text.fold()).map { it.value.take(5) }.toSet()

/** Faits utilisables dans la réponse du modèle. Un petit modèle invente parfois : chaque mot utile doit venir des messages. */
internal fun learnedFrom(reply: String, prompt: String): List<String> {
    val said = stems(prompt.substringAfter("Messages de l’utilisateur :"))
    return reply.lines().mapNotNull { raw ->
        val line = raw.replace("*", "").trim().trimStart('-', '•', ' ').trimEnd('.', ' ')
        val head = line.substringBefore(':', "").trim(); val value = line.substringAfter(':', "").trim()
        if (head.length !in 2..34 || value.length !in 2..160 || line.fold().contains(secret)) return@mapNotNull null
        val words = stems(value) - setOf("les", "des", "une", "est", "pour", "dans", "avec", "appel", "aime", "habit", "utili", "prefe", "nomme", "ses", "son", "sur")
        if (words.isEmpty() && value.length > 3 || words.count { it in said } * 3 < words.size * 2) return@mapNotNull null
        val kind = head.fold()
        (if ("projet" in value.fold()) "Projets" else if ("repons" in kind || "repond" in kind) "Réponses" else names[kind] ?: head.replaceFirstChar(Char::uppercase)) + " : " + value.replaceFirstChar(Char::uppercase)
    }.distinctBy { it.fold() }.take(6)
}

/** Ajoute ces faits. Ce que l’utilisateur a demandé de retenir n’est jamais modifié. */
internal fun merged(known: List<Fact>, fresh: List<String>, now: Long, max: Int): List<Fact> {
    var list = known
    var id = maxOf(now, (known.maxOfOrNull { it.id } ?: 0L) + 1)
    for (text in fresh) {
        val head = subject(text); val words = stems(text.substringAfter(':'))
        // Déjà su, avec d’autres mots.
        if (list.any { old -> stems(old.text).let { o -> words.isNotEmpty() && words.all { it in o } } }) continue
        if (head in single && list.any { !it.learned && subject(it.text) == head }) continue
        list = list.filterNot { old -> old.learned && subject(old.text) == head && (head in single || stems(old.text.substringAfter(':')).let { o -> o.isNotEmpty() && words.containsAll(o) }) } + Fact(id++, text, true)
    }
    val extra = list.count { it.learned } - max
    if (extra <= 0) return list
    val gone = list.filter { it.learned }.sortedBy { it.id }.take(extra).map { it.id }.toSet()
    return list.filterNot { it.id in gone }
}

/** Partage les souvenirs : ceux que le modèle a toujours sous les yeux, et les autres, donnés seulement quand la question s’en approche. */
internal fun profile(facts: List<Fact>, room: Int): Pair<List<Fact>, List<Fact>> {
    var left = room
    val always = facts.sortedWith(compareBy({ it.learned }, { subject(it.text) !in single }, { -it.id })).filter { f -> (f.text.length + 3 <= left).also { if (it) left -= f.text.length + 3 } }.map { it.id }.toSet()
    return facts.partition { it.id in always }
}
internal fun related(rest: List<Fact>, question: String, room: Int): String {
    if (rest.isEmpty() || room < 200) return ""
    val words = stems(question) - setOf("les", "des", "une", "est", "pour", "dans", "avec", "que", "qui", "quoi", "comme", "mon", "mes", "tes", "fais", "donne")
    val near = rest.map { it to stems(it.text).count { w -> w in words } }.filter { it.second > 0 }.sortedByDescending { it.second }.take(4).map { it.first.text }
    return if (near.isEmpty()) "" else "[Tu sais aussi de l’utilisateur : " + near.joinToString(" ; ").take(room) + "]\n"
}
