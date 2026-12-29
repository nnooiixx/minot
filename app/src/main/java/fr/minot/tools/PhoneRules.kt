package fr.minot.tools

import fr.minot.actions.moment
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ordre simple, compris sans modèle : la réponse est immédiate, même avec un petit modèle. */
data class Order(val tool: String, val arguments: JSONObject)
private fun order(tool: String, vararg args: Pair<String, Any>) = Order(tool, JSONObject().apply { args.forEach { (k, v) -> put(k, v) } })
private fun rx(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

private val lead = rx("""^(?:minot[ ,]+)?(?:(?:s'il te pla[iî]t|stp)[ ,]+)?(?:(?:est-ce que )?tu peux |peux-tu |pourrais-tu |je veux que tu |j'aimerais que tu )?(?:me |m')?""")
private val tail = rx("""[ ,]*(?:s'il te pla[iî]t|stp|merci)?[ ?.!]*$""")
private val torch = rx("""^(allumer?|active[rz]?|mets|mettre|[ée]teins|[ée]teindre|coupe[rz]?|d[ée]sactive[rz]?)(?:-moi)? (?:la |le |ma )?(?:lampe(?: torche)?|torche|flash|lumi[èe]re du t[ée]l[ée]phone)(?: du t[ée]l[ée]phone)?$""")
private val level = rx("""^(?:met(?:s|tre)|r[èe]gler?|monter?|baisser?|pousser?) (?:le |du )?(?:son|volume)(?: du t[ée]l[ée]phone)?(?: [àa])? (\d{1,3}) ?%?$""")
private val louder = rx("""^(monter?|augmenter?|baisser?|diminuer?|couper?)(?: un peu)? (?:le |du )?(?:son|volume)(?: du t[ée]l[ée]phone)?(?: un peu)?$""")
private val ringer = rx("""^(?:met(?:s|tre)|passer?)(?:-toi| toi)? (?:le |mon )?(?:t[ée]l[ée]phone )?(?:en |sur )(?:mode )?(silencieux|silence|vibreur|vibration|sonnerie|normal)$""")
private val media = rx("""^(?:(?:met(?:s|tre) )?(?:la musique )?(?:en |sur )?pause|(?:arr[êe]te|coupe) la musique|(?:passer? )?(?:à )?(?:la )?(?:musique|chanson|piste) (suivante|pr[ée]c[ée]dente)|(?:reprends|relance|remets) (?:la )?(musique|lecture))$""")
private val song = rx("""^(?:joue[rz]?|met(?:s|tre)|lance[rz]?|[ée]couter)(?:-moi)? (?:de la musique (?:de |d')|la (?:chanson|musique) (?:de |d')?|la playlist |l'album |une chanson (?:de |d'))(.{2,60})$""")
private val launch = rx("""^(?:ouvre|ouvrir|lance[rz]?|d[ée]marre[rz]?)(?:-moi)? (?:l'application |l'appli |l'app )?(.{2,34})$""")
private val route = rx("""^(?:(?:emm[èe]ne|am[èe]ne|guide|conduis)[- ]moi|itin[ée]raire|navigue[rz]?|(?:le |montre-moi le |donne-moi le )?(?:chemin|trajet)) (?:pour (?:aller )?)?(?:(?:jusqu')?(?:à |au |aux )|vers |chez )(.{2,90})$""")
private val where = rx("""^(?:o[ùu] (?:suis-je|est-ce que je suis|je suis|on est)|je suis o[ùu]|(?:je suis|on est|suis-je) dans quelle ville|dans quelle ville (?:suis-je|je suis|est-ce que je suis|on est))(?: (?:en ce moment|l[àa]|actuellement))?$""")
private val nearby = rx("""^(?:(?:trouve|cherche|montre|donne|indique)[rz]?(?:-moi)? |(?:o[ùu] (?:est|sont|se trouve(?:nt)?|y a-t-il|il y a|trouver|je peux trouver)|(?:est-ce qu')?il y a|y a-t-il|je cherche|je veux) )?(?:un |une |des |le |la |les |l'|du |de la )?(.{3,50}?) (?:(?:le |la |les )?plus proches?(?: de moi| d'ici)?|(?:tout |juste )?(?:pr[èe]s|autour) (?:de moi|d'ici)|[àa] (?:proximit[ée]|c[ôo]t[ée])(?: de moi)?|dans (?:le|mon) (?:coin|quartier)|aux? alentours)$""")
private val tune = rx("""^(?:c'est quoi|quelle est|c'est qui|quel est) (?:cette |la |ce |le )?(?:musique|chanson|morceau|titre)(?: (?:qui passe|en cours|l[àa]|que j'[ée]coute))?$""")
private val dial = rx("""^(?:appelle[rz]?|appeler|t[ée]l[ée]phoner? (?:à|au)|passe un appel à) (?!moi\b|ça\b|cela\b|un\b|une\b|les?\b(?! \d)|la\b|l'|[cç]e|cette)([+\d][\d .]{1,18}|\p{L}[\p{L}'-]*(?: \p{L}[\p{L}'-]*){0,2})$""")
private val battery = rx("""^(?:(?:il me |me )?reste(?: combien)?(?: de)? batterie|combien (?:de batterie|(?:il (?:me )?)?reste(?:-t-il)?(?: de| la)? batterie).{0,18}|j'ai combien de batterie|(?:quel est )?(?:le |mon )?(?:niveau|pourcentage|[ée]tat) de (?:la |ma )?batterie|(?:l')?[ée]tat (?:du|de mon) t[ée]l[ée]phone|(?:il me reste )?combien (?:d'espace|de stockage|de place)(?: libre| il me reste| me reste-t-il)?(?: sur (?:le|mon) t[ée]l[ée]phone)?)$""")
private val addTo = rx("""^(?:r?ajoute[rz]?|met(?:s|tre)|note[rz]?|marque[rz]?) (.{2,120}?) (?:à|sur|dans) (?:ma liste|la liste (?=de courses|des courses|de t[âa]ches))(?: (?:de |des |d')?(.{2,30}))?$""")
private val takeOff = rx("""^(?:retire[rz]?|enl[èe]ve[rz]?|supprime[rz]?|raye[rz]?|barre[rz]?|coche[rz]?) (.{2,120}?) (?:de|sur|dans) (?:ma liste|la liste (?=de courses|des courses|de t[âa]ches))(?: (?:de |des |d')?(.{2,30}))?$""")
private val show = rx("""^(?:(?:montre|affiche|lis|donne|ouvre)(?:-moi)? |(?:qu'est-ce qu'il y a|qu'y a-t-il|il y a quoi|j'ai quoi) (?:sur|dans) )?ma liste(?: (?:de |des |d')?(.{2,30}))?$""")
private val wipe = rx("""^(?:vide[rz]?|efface[rz]?) (?:ma liste|la liste (?=de courses|des courses))(?: (?:de |des |d')?(.{2,30}))?$""")
private val panel = rx("""^(?:(ouvre|affiche|va dans) (?:les )?(?:r[ée]glages|param[èe]tres)(?: (?:du |de la |de l'|de |d'))?|(?:active[rz]?|d[ée]sactive[rz]?|coupe[rz]?|allume[rz]?|[ée]teins|[ée]teindre) (?:le |la |les |l')?)(wi-?fi|bluetooth|son|[ée]cran|luminosit[ée]|batterie|mode avion|donn[ée]es mobiles|localisation|gps|nfc)?$""")
private val inbox = rx("""^(?:(?:lis|montre|affiche|donne)(?:-moi)? (?:mes )?(?:derni[èe]res )?notifications|(?:j'ai|ai-je|est-ce que j'ai) (?:quoi comme |des |re[çc]u des )?(?:nouvelles )?notifications|mes notifications)$""")
private val digest = rx("""^(?:r[ée]sume[rz]?|fais(?:-moi)? (?:un |le )r[ée]sum[ée] de)(?:-moi)? mes notifications$""")
private val planning = rx("""(?<!\p{L})(?:agenda|calendrier|rendez-vous|rdv|planning|emploi du temps)\b""")
private val asksPlan = rx("""^(?:j'ai|ai-je|qu'est-ce que j'ai|quels? (?:sont|est)|c'est quoi|quand (?:est|a)|montre|affiche|lis|donne|mon |mes |il y a quoi|on a|quoi)""")
private val asksDay = rx("""^(?:j'ai quoi(?: de pr[ée]vu)?|qu'est-ce que j'ai(?: de pr[ée]vu)?|j'ai quelque chose(?: de pr[ée]vu)?|on a quoi(?: de pr[ée]vu)?) (?:.{0,3})(aujourd'hui|demain|apr[èe]s-demain|ce (?:matin|midi|soir|week-end)|cet apr[èe]s-midi|cette semaine|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)$""")

/** null si la phrase n’est pas un ordre simple. [app] dit si une application installée porte ce nom. [capable] : un modèle peut résumer. */
internal fun phoneOrder(input: String, now: Long = System.currentTimeMillis(), capable: Boolean = false, app: (String) -> Boolean): Order? {
    if (input.length > 180 || '\n' in input.trim()) return null
    val text = input.trim().replace('’', '\'').replace('\u00a0', ' ').replace(lead, "").replace(tail, "")
    fun yes(verb: String) = verb.lowercase().let { it.startsWith("allum") || it.startsWith("activ") || it.startsWith("met") }
    torch.find(text)?.let { return order("lampe", "etat" to if (yes(it.groupValues[1])) "on" else "off") }
    level.find(text)?.let { return order("volume", "niveau" to it.groupValues[1].toInt().coerceIn(0, 100)) }
    louder.find(text)?.let { m -> val v = m.groupValues[1].lowercase(); return order("volume", "niveau" to if (v.startsWith("coup")) "0" else if (v.startsWith("mont") || v.startsWith("aug")) "+15" else "-15") }
    ringer.find(text)?.let { m -> val v = m.groupValues[1].lowercase(); return order("sonnerie", "mode" to if (v.startsWith("sil")) "silence" else if (v.startsWith("vib")) "vibreur" else "normal") }
    media.find(text)?.let { m -> return order("musique", "action" to when { m.groupValues[1].startsWith("s", true) -> "suivant"; m.groupValues[1].isNotEmpty() -> "precedent"; m.groupValues[2].isNotEmpty() -> "lecture"; else -> "pause" }) }
    song.find(text)?.let { return order("musique", "action" to "chercher", "titre" to it.groupValues[1]) }
    addTo.find(text)?.let { return order("liste", "action" to "ajouter", "liste" to listName(it.groupValues[2]), "element" to it.groupValues[1].replaceFirst(rx("^(?:du |de la |de l'|des |le |la |les |un |une )"), "")) }
    takeOff.find(text)?.let { return order("liste", "action" to "retirer", "liste" to listName(it.groupValues[2]), "element" to it.groupValues[1].replaceFirst(rx("^(?:du |de la |de l'|des |le |la |les |un |une )"), "")) }
    show.find(text)?.let { return order("liste", "action" to "lire", "liste" to listName(it.groupValues[1])) }
    wipe.find(text)?.let { return order("liste", "action" to "vider", "liste" to listName(it.groupValues[1])) }
    panel.find(text)?.takeIf { it.groupValues[1].isNotEmpty() || it.groupValues[2].isNotEmpty() }?.let { return order("reglages", "page" to it.groupValues[2].lowercase()) }
    route.find(text)?.let { return order("itineraire", "lieu" to it.groupValues[1]) }
    if (where.matches(text)) return order("position")
    if (tune.matches(text)) return order("musique_en_cours")
    nearby.find(text)?.takeIf { m -> m.groupValues[1].split(' ').size < 6 && !rx("""quoi|que |qui |faire|[ée]v[ée]nement|meilleur|bons?\b|bonnes?\b|ouvert|garde|pas cher|sympa|avis""").containsMatchIn(m.groupValues[1]) }?.let { return order("lieux_autour", "quoi" to it.groupValues[1]) }
    dial.find(text)?.let { return order("appeler", "qui" to it.groupValues[1]) }
    if (battery.matches(text)) return order("etat")
    if (inbox.matches(text) || !capable && digest.matches(text)) return order("notifications")
    launch.find(text)?.let { m -> m.groupValues[1].removePrefix("l'").removePrefix("le ").removePrefix("la ").let { if (app(it)) return order("ouvrir_application", "nom" to it) } }
    val planned = asksDay.containsMatchIn(text) || planning.containsMatchIn(text) && asksPlan.containsMatchIn(text) && text.length < 80
    if (planned) {
        val week = rx("semaine|prochains? jours|prochains").containsMatchIn(text)
        val at = if (week) null else moment(text.replace(planning, "").replace(rx("""^quels? (?:sont|est)"""), ""), now)?.at
        val weekend = "week-end" in text
        val start = if (weekend) java.util.Calendar.getInstance().apply { timeInMillis = now; while (get(java.util.Calendar.DAY_OF_WEEK) !in listOf(7, 1)) add(java.util.Calendar.DATE, 1) }.timeInMillis else at ?: now
        return order("agenda", "debut" to SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(start)), "jours" to if (weekend) 2 else if (at != null) 1 else if ("prochain " in text) 30 else 7)
    }
    return null
}
internal fun listName(raw: String): String = raw.trim().lowercase().removePrefix("des ").removePrefix("de ").ifEmpty { "courses" }
