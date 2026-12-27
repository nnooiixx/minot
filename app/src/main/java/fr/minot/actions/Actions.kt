package fr.minot.actions

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Ce que Groak peut faire sur le téléphone. La demande est comprise par des règles, jamais par le modèle. */
sealed interface PhoneAction {
    data class Timer(val seconds: Int) : PhoneAction
    data class Alarm(val hour: Int, val minute: Int, val at: Long) : PhoneAction
    data class Remind(val at: Long, val text: String) : PhoneAction
    data class Event(val at: Long, val title: String, val allDay: Boolean) : PhoneAction
    data class Message(val body: String, val to: String?, val mail: Boolean) : PhoneAction
    /** Réponse immédiate, sans modèle ni accord : un calcul ou une précision manquante. */
    data class Reply(val text: String, val incomplete: Boolean = false) : PhoneAction
}

// Pas de \b à côté d’une lettre accentuée : Android et la JVM ne la classent pas pareil.
private fun rx(pattern: String) = Regex(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val numbers = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10,
    "onze" to 11, "douze" to 12, "quinze" to 15, "vingt" to 20, "trente" to 30, "quarante" to 40, "quarante-cinq" to 45, "cinquante" to 50, "soixante" to 60)
private const val COUNT = """\d{1,4}|une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze|quinze|vingt|trente|quarante(?:-cinq)?|cinquante|soixante"""
private fun count(raw: String) = raw.toIntOrNull() ?: numbers[raw.lowercase()] ?: 0

private val clock = rx("""\b(\d{1,2})\s?h(?:eures?)?\s?(\d{2})\b(?:\s?min(?:utes?)?)?""")
private val half = rx("""\b(?:une )?demi[- ]?heure\b""")
private val quarter = rx("""\b(trois |un )?quarts? d'heure\b""")
private val piece = rx("""\b($COUNT)\s?(secondes?|sec|s|minutes?|min|mn|heures?|h|jours?|semaines?)\b(\s+et demie)?""")

/** Durée en secondes, par exemple « 1 h 30 » ou « trois quarts d’heure ». */
internal fun duration(text: String): Int? {
    clock.find(text)?.let { return it.groupValues[1].toInt() * 3600 + it.groupValues[2].toInt() * 60 }
    half.find(text)?.let { return 1800 }
    quarter.find(text)?.let { return if (it.groupValues[1].startsWith("trois", true)) 2700 else 900 }
    var total = 0L
    piece.findAll(text).forEach { m ->
        val unit = m.groupValues[2].lowercase().let { when { it.startsWith("s") && !it.startsWith("sem") -> 1L; it.startsWith("m") -> 60L; it.startsWith("h") -> 3600L; it.startsWith("j") -> 86_400L; else -> 604_800L } }
        total += count(m.groupValues[1]) * unit + if (m.groupValues[3].isNotEmpty()) unit / 2 else 0
    }
    return total.takeIf { it in 1..63_000_000 }?.toInt()
}

internal data class Moment(val at: Long, val timed: Boolean, val rest: String)
private val months = listOf("janvier", "f[ée]vrier", "mars", "avril", "mai", "juin", "juillet", "ao[uû]t", "septembre", "octobre", "novembre", "d[ée]cembre")
private val days = listOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")
private const val PART = """matin|midi|apr[èe]s[- ]midi|soir"""
private val relative = rx("""\bdans\s+((?:(?:une )?demi[- ]?heure|(?:trois |un )?quarts? d'heure|(?:$COUNT)\s?(?:secondes?|minutes?|min|mn|heures?|h|jours?|semaines?)(?:\s?\d{2}\b)?(?:\s+et demie)?)(?:\s+et\s+(?:$COUNT)\s?(?:minutes?|min))?)""")
private val near = rx("""\b(aujourd'hui|ce(?:t)?(?=\s+(?:$PART))|demain|apr[èe]s-demain)(?:\s+($PART))?""")
private val weekday = rx("""\b(?:le |ce )?(${days.joinToString("|")})(?:\s+prochain)?(?:\s+($PART))?\b""")
private val dated = rx("""\b(?:le\s+)?(\d{1,2}|1er)\s+(${months.joinToString("|")})(?:\s+(\d{4}))?\b""")
private val slashed = rx("""\b(?:le\s+)(\d{1,2})/(\d{1,2})(?:/(\d{4}))?\b""")
private val hour = rx("""(?:(?<!\p{L})(?:à|a|vers|pour|dès)\s+)?(?:\b(\d{1,2})\s?(?:heures?|h|:)(?:\s?([0-5]\d))?\b|\b(midi|minuit)\b)(?:\s+(et quart|et demie?|moins le quart))?(?:\s+(?:du |de l')?($PART))?""")

/** Retire la date de la phrase et la calcule. Une heure déjà passée désigne le lendemain. */
internal fun moment(text: String, now: Long): Moment? {
    relative.find(text)?.let { m -> duration(m.groupValues[1])?.let { return Moment(now + it * 1000L, true, cut(text, m.range)) } }
    val day = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    var rest = text
    var part: String? = null
    var dayFound = true
    val near = near.find(rest); val date = dated.find(rest); val slash = slashed.find(rest); val week = weekday.find(rest)
    when {
        near != null -> {
            val word = near.groupValues[1].lowercase()
            part = near.groupValues[2]
            day.add(Calendar.DATE, if (word == "demain") 1 else if (word.endsWith("-demain")) 2 else 0)
            rest = cut(rest, near.range)
        }
        date != null || slash != null -> {
            val m = (date ?: slash)!!
            val number = m.groupValues[1].removeSuffix("er").toInt()
            val month = if (date != null) months.indexOfFirst { rx(it).matches(m.groupValues[2]) } else m.groupValues[2].toInt() - 1
            if (month !in 0..11 || number !in 1..31) return null
            day.isLenient = false
            day.set(Calendar.DAY_OF_MONTH, 1); day.set(Calendar.MONTH, month); day.set(Calendar.DAY_OF_MONTH, number)
            m.groupValues[3].toIntOrNull()?.let { day.set(Calendar.YEAR, it) }
            try { day.timeInMillis } catch (_: IllegalArgumentException) { return null }
            day.isLenient = true
            if (m.groupValues[3].isEmpty() && day.timeInMillis < now - 86_400_000L) day.add(Calendar.YEAR, 1)
            rest = cut(rest, m.range)
        }
        week != null -> {
            part = week.groupValues[2]
            val wanted = days.indexOf(week.groupValues[1].lowercase()) + 1
            var ahead = (wanted - day.get(Calendar.DAY_OF_WEEK) + 7) % 7
            if (ahead == 0) ahead = 7
            day.add(Calendar.DATE, ahead)
            rest = cut(rest, week.range)
        }
        else -> dayFound = false
    }
    val time = hour.find(rest)
    if (!dayFound && time == null) return null
    if (time != null) {
        val named = time.groupValues[3].lowercase()
        var h = when (named) { "midi" -> 12; "minuit" -> 0; else -> time.groupValues[1].toInt() }
        var minutes = time.groupValues[2].toIntOrNull() ?: 0
        when (time.groupValues[4].lowercase()) { "et quart" -> minutes = 15; "et demi", "et demie" -> minutes = 30; "moins le quart" -> { h -= 1; minutes = 45 } }
        val moment = time.groupValues[5].ifEmpty { part.orEmpty() }.lowercase()
        if (h in 1..11 && (moment == "soir" || moment.startsWith("apr"))) h += 12
        if (h !in 0..24) return null
        day.set(Calendar.HOUR_OF_DAY, h); day.set(Calendar.MINUTE, minutes)
        if (named == "minuit" && dayFound) day.add(Calendar.DATE, 1)
        if (!dayFound && day.timeInMillis <= now) day.add(Calendar.DATE, 1)
        rest = cut(rest, time.range)
    } else {
        day.set(Calendar.MINUTE, 0)
        day.set(Calendar.HOUR_OF_DAY, when { part.isNullOrEmpty() -> 9; part.equals("matin", true) -> 9; part.equals("midi", true) -> 12; part.equals("soir", true) -> 19; else -> 15 })
    }
    return Moment(day.timeInMillis, time != null || !part.isNullOrEmpty(), rest)
}
private fun cut(text: String, range: IntRange) = (text.substring(0, range.first) + " " + text.substring(range.last + 1)).replace(Regex("\\s+"), " ").trim()
private fun tidy(text: String) = text.replace(Regex("""^[\s,:.]+|[\s,.!;:]+$"""), "").replace(Regex("""(?i)^(?:de |d'|que |qu'|pour |à |:)\s*"""), "")
    .replace(Regex("""(?i)\s+(?:à|le|pour|de)$"""), "").trim().replaceFirstChar(Char::uppercase)

private val polite = rx("""^(?:(?:groak|groac|croak|minot)[ ,]+)?(?:s'il te pla[iî]t[ ,]+)?(?:(?:est-ce que )?tu peux |peux-tu |pourrais-tu |j'aimerais que tu |je veux que tu )?""")
private val howTo = rx("""^(?:comment|pourquoi|quand|quel|quelle|qu'|que |c'est|explique|existe|y a-t-il)""")
private val timer = rx("""\b(?:minuteurs?|minuterie|timer|compte à rebours)\b""")
private val alarm = rx("""^(?:r[ée]veille[- ]moi|(?:met(?:s|tre)|r[èe]gle[r]?|programme[r]?|active[r]?) (?:un |une |mon |le |l')?(?:r[ée]veil|alarme))\b""")
private val remind = rx("""^(?:rappelle[- ]moi|rappeler|(?:met(?:s|tre)|cr[ée]e[r]?|ajoute[r]?|programme[r]?|fais) (?:moi |-moi )?(?:un |le )?rappel)\b""")
private val agenda = rx("""\s*(?<!\p{L})(?:dans |à |sur )(?:mon |l'|le )(?:agenda|calendrier)\b""")
private val event = rx("""^(?:ajoute[r]?|cr[ée]e[r]?|met(?:s|tre)|note[r]?|planifie[r]?|programme[r]?|inscri(?:s|re)) """)
private val meeting = rx("""(?<!\p{L})(?:rendez-vous|rdv|r[ée]union|[ée]v[ée]nement)\b""")
private val message = rx("""^(?:envoie|envoyer|[ée]cris|[ée]crire|pr[ée]pare[r]?|r[ée]dige[r]?) (?:lui )?(?:un |une )?(sms|texto|message|mail|e-mail|courriel)(?: à (.{2,40}?))?(?:\s*:\s*| (?:pour (?:lui |leur )?dire|disant|qui dit) (que |qu'|:\s*)?)(.{2,600})$""")

/** null si la phrase n’est pas une demande d’action. Le doute profite à la conversation. */
internal fun actionFor(input: String, now: Long = System.currentTimeMillis()): PhoneAction? {
    val text = input.trim().replace('’', '\'').replace('\u00a0', ' ').replace('\u202f', ' ')
    if (text.length > 700) return null
    calculate(text)?.let { return PhoneAction.Reply(it) }
    val order = text.replaceFirst(polite, "").trimEnd(' ', '?', '.', '!')
    if (order.contains('\n') && !message.containsMatchIn(order)) return null
    if (howTo.containsMatchIn(order)) return null
    if (timer.containsMatchIn(order) && order.length < 90) {
        val seconds = duration(order) ?: return if (rx("^(?:met|lance|d[ée]marre|r[èe]gle|programme|cr[ée]e)").containsMatchIn(order)) PhoneAction.Reply("Pour combien de temps ?", true) else null
        return if (seconds <= 86_400) PhoneAction.Timer(seconds) else PhoneAction.Reply("Un minuteur dure 24 heures au maximum. Demande-moi plutôt un rappel.")
    }
    if (alarm.containsMatchIn(order)) {
        val at = moment(order, now) ?: return PhoneAction.Reply("À quelle heure ?", true)
        if (!at.timed) return PhoneAction.Reply("À quelle heure ?", true)
        if (at.at - now > 86_400_000L) return PhoneAction.Remind(at.at, "Réveil")
        return Calendar.getInstance().apply { timeInMillis = at.at }.let { PhoneAction.Alarm(it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE), at.at) }
    }
    if (remind.containsMatchIn(order)) {
        val what = order.replaceFirst(remind, "").trim()
        // « Rappelle-moi qui était Napoléon » est une question.
        if (rx("^(?:qui|quoi|ce que|ce qu'|comment|pourquoi|la |le nom|les )").containsMatchIn(what) && moment(what, now) == null) return null
        val at = moment(what, now) ?: return PhoneAction.Reply("Quand dois-je te le rappeler ?", true)
        if (at.at <= now) return PhoneAction.Reply("Ce moment est déjà passé. Donne-moi une autre heure.", true)
        return PhoneAction.Remind(at.at, tidy(at.rest).ifEmpty { "Rappel" })
    }
    message.find(order)?.let { m ->
        var body = m.groupValues[4].trim()
        if (m.groupValues[3].isNotEmpty() || !order.contains(':')) body = body.removePrefix("que ").replace(Regex("^qu'"), "")
        return PhoneAction.Message(body.replaceFirstChar(Char::uppercase), m.groupValues[2].ifEmpty { null }, m.groupValues[1].contains("mail", true) || m.groupValues[1].equals("courriel", true))
    }
    if (event.containsMatchIn(order) && (agenda.containsMatchIn(order) || meeting.containsMatchIn(order))) {
        val at = moment(order.replace(agenda, ""), now) ?: return PhoneAction.Reply("Pour quel jour et quelle heure ?", true)
        return PhoneAction.Event(at.at, tidy(at.rest.replaceFirst(event, "").replaceFirst(rx("^(?:un |une |le |la |mon |ma )"), "")).ifEmpty { "Rendez-vous" }, !at.timed)
    }
    return null
}

internal fun spell(seconds: Int): String {
    val parts = listOf(seconds / 3600 to "heure", seconds % 3600 / 60 to "minute", seconds % 60 to "seconde").filter { it.first > 0 }
    return parts.joinToString(" et ") { (n, unit) -> "$n $unit" + if (n > 1) "s" else "" }
}
internal fun spell(at: Long, timed: Boolean = true): String =
    SimpleDateFormat(if (timed) "EEEE d MMMM 'à' H'h'mm" else "EEEE d MMMM", Locale.FRANCE).format(Date(at)).replace("h00", " h").replace(Regex("(\\d)h(\\d)"), "$1 h $2")

/** Question posée avant d’agir. */
internal fun PhoneAction.question(): String = when (this) {
    is PhoneAction.Timer -> "Lancer un minuteur de ${spell(seconds)} ?"
    is PhoneAction.Alarm -> "Régler un réveil ${spell(at)} ?"
    is PhoneAction.Remind -> "Te rappeler « $text » ${spell(at)} ?"
    is PhoneAction.Event -> "Préparer « $title » ${spell(at, !allDay)} dans ton agenda ?"
    is PhoneAction.Message -> "Préparer ce ${if (mail) "mail" else "message"}${to?.let { " pour $it" }.orEmpty()} ?"
    is PhoneAction.Reply -> text
}
internal fun PhoneAction.detail(): String = when (this) {
    is PhoneAction.Timer, is PhoneAction.Alarm -> "Groak utilise l’application Horloge du téléphone."
    is PhoneAction.Remind -> "Tu recevras une notification. Le rappel reste chiffré sur ton téléphone."
    is PhoneAction.Event -> "Ton agenda s’ouvrira avec l’événement rempli. Rien n’est enregistré sans toi."
    is PhoneAction.Message -> "« $body »\nTu choisis le destinataire et tu envoies toi-même."
    is PhoneAction.Reply -> ""
}
