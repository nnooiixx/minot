package fr.minot.tools

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.StatFs
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.minot.actions.*
import fr.minot.memory.Vault
import fr.minot.text.fold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun p(name: String, kind: String, required: Boolean = true, note: String = "") = Param(name, kind, note, required)
/** Ce que Groak sait faire sur le téléphone. */
internal val PHONE_TOOLS = listOf(
    Tool("lampe", "allumer ou éteindre la lampe", listOf(p("etat", "\"on\" ou \"off\""))),
    Tool("volume", "régler le volume du son", listOf(p("niveau", "nombre", note = "de 0 à 100"))),
    Tool("sonnerie", "changer le mode de sonnerie", listOf(p("mode", "\"normal\" ou \"vibreur\" ou \"silence\""))),
    Tool("musique", "contrôler ou lancer de la musique", listOf(p("action", "\"lecture\" ou \"pause\" ou \"suivant\" ou \"precedent\" ou \"chercher\""), p("titre", "texte", false, "artiste ou chanson, avec chercher"))),
    Tool("ouvrir_application", "ouvrir une application installée", listOf(p("nom", "texte"))),
    Tool("itineraire", "ouvrir le trajet vers un lieu", listOf(p("lieu", "texte"))),
    Tool("lieux_autour", "montrer sur la carte les lieux proches de l’utilisateur", listOf(p("quoi", "texte", note = "pharmacie, restaurant italien…"))),
    Tool("position", "savoir dans quelle ville est l’utilisateur"),
    Tool("presse_papiers", "lire le dernier texte copié"),
    Tool("musique_en_cours", "savoir quel morceau est joué"),
    Tool("appeler", "préparer un appel", listOf(p("qui", "texte", note = "nom du contact ou numéro"))),
    Tool("contact", "trouver le numéro d’un contact", listOf(p("nom", "texte"))),
    Tool("message", "préparer un SMS ou un mail, sans l’envoyer", listOf(p("texte", "texte"), p("qui", "texte", false, "nom du contact ou numéro"), p("moyen", "\"sms\" ou \"mail\"", false)), false),
    Tool("agenda", "lire les rendez-vous", listOf(p("debut", "texte", note = "premier jour, AAAA-MM-JJ"), p("jours", "nombre", false, "nombre de jours"))),
    Tool("rendez_vous", "préparer un rendez-vous dans l’agenda", listOf(p("titre", "texte"), p("quand", "texte", note = "AAAA-MM-JJTHH:MM")), false),
    Tool("rappel", "programmer un rappel", listOf(p("texte", "texte"), p("quand", "texte", note = "AAAA-MM-JJTHH:MM")), false),
    Tool("reveil", "régler un réveil dans les prochaines 24 heures", listOf(p("heure", "texte", note = "HH:MM")), false),
    Tool("minuteur", "lancer un minuteur", listOf(p("minutes", "nombre")), false),
    Tool("notifications", "lire les notifications reçues", listOf(p("application", "texte", false))),
    Tool("liste", "gérer une liste, par exemple de courses", listOf(p("action", "\"lire\" ou \"ajouter\" ou \"retirer\" ou \"vider\""), p("liste", "texte", false, "nom, courses par défaut"), p("element", "texte", false, "séparés par des virgules"))),
    Tool("etat", "batterie, réseau, sonnerie et espace libre du téléphone"),
    Tool("reglages", "ouvrir une page des réglages du téléphone", listOf(p("page", "\"wifi\" ou \"bluetooth\" ou \"son\" ou \"écran\" ou \"batterie\" ou \"mode avion\" ou \"localisation\""))),
)
private const val PHONE_ABOUT = "agir sur ce téléphone : lampe, volume, musique, ouvrir une application, itinéraire, lieux autour, texte copié, appeler, contacts, message, agenda, rendez-vous, rappel, réveil, minuteur, notifications, batterie, listes, réglages"
internal fun phoneConnector(off: Set<String>) = Connector(PHONE, "Téléphone", PHONE_ABOUT, tools = PHONE_TOOLS, off = off)
/** Ces résultats contiennent des données personnelles : rien ne part ensuite vers un serveur sans accord. */
internal val PRIVATE_TOOLS = setOf("agenda", "contact", "appeler", "notifications", "liste", "message", "presse_papiers")
internal const val NOTICES = "notifications"

class Phone(private val context: Context, private val vault: Vault, private val performer: Performer, private val whereabouts: fr.minot.place.Whereabouts) {
    /** Autorisation Android qui manque pour cet outil, ou null. */
    fun missing(tool: String, arguments: JSONObject = JSONObject()): String? {
        val need = when (tool) {
            "agenda" -> Manifest.permission.READ_CALENDAR
            "contact" -> Manifest.permission.READ_CONTACTS
            "appeler", "message" -> if (arguments.optString("qui").let { it.isBlank() || isNumber(it) }) return null else Manifest.permission.READ_CONTACTS
            "position" -> fr.minot.place.Whereabouts.NEED
            "notifications", "musique_en_cours" -> return if (context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)) null else NOTICES
            "rappel" -> if (android.os.Build.VERSION.SDK_INT < 33) return null else Manifest.permission.POST_NOTIFICATIONS
            else -> return null
        }
        return need.takeIf { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
    }
    /** Action à confirmer, avec les mêmes mots que les demandes comprises par des règles. */
    fun toConfirm(tool: String, a: JSONObject): PhoneAction? = when (tool) {
        "minuteur" -> (a.optDouble("minutes") * 60).takeIf { it in 1.0..86_400.0 }?.let { PhoneAction.Timer(it.toInt()) }
        "reveil" -> Regex("(\\d{1,2})[:h](\\d{2})?").find(a.optString("heure"))?.let { m ->
            val day = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, m.groupValues[1].toInt().coerceIn(0, 23)); set(Calendar.MINUTE, m.groupValues[2].toIntOrNull() ?: 0); set(Calendar.SECOND, 0); if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DATE, 1) }
            PhoneAction.Alarm(day.get(Calendar.HOUR_OF_DAY), day.get(Calendar.MINUTE), day.timeInMillis) }
        "rappel" -> time(a.optString("quand"))?.takeIf { it > System.currentTimeMillis() }?.let { PhoneAction.Remind(it, a.optString("texte")) }
        "rendez_vous" -> time(a.optString("quand"))?.let { PhoneAction.Event(it, a.optString("titre"), 'T' !in a.optString("quand") && ':' !in a.optString("quand")) }
        "message" -> PhoneAction.Message(a.optString("texte"), a.optString("qui").ifEmpty { null }, a.optString("moyen") == "mail")
        else -> null
    }
    fun confirmed(action: PhoneAction): String = performer.run(if (action is PhoneAction.Message && action.to != null && !action.mail) action.copy(to = number(action.to).first ?: action.to) else action)

    suspend fun run(tool: String, a: JSONObject): Use = withContext(Dispatchers.IO) {
        fun done(text: String, ok: Boolean = true) = Use("Téléphone", tool, readable(a), text, ok, tool in PRIVATE_TOOLS)
        try {
            when (tool) {
                "lampe" -> (a.optString("etat").fold() in setOf("on", "true", "allumer", "allumee")).let { torch(it); done(if (it) "Lampe allumée." else "Lampe éteinte.") }
                "volume" -> done(volume(a.optString("niveau")))
                "sonnerie" -> ringer(a.optString("mode").fold()).let { done(it.first, it.second) }
                "musique" -> music(a.optString("action").fold(), a.optString("titre")).let { done(it.first, it.second) }
                "ouvrir_application" -> { val app = findApp(a.optString("nom")); if (app == null) done("Aucune application « ${a.optString("nom")} » sur ce téléphone.", false) else { context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.second).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); done("J’ouvre ${app.first}.") } }
                "itineraire" -> { val place = Uri.encode(a.optString("lieu")); if (view("google.navigation:q=$place") || view("geo:0,0?q=$place")) done("J’ouvre le trajet vers ${a.optString("lieu")}.") else done("Aucune application de cartes n’a répondu.", false) }
                "lieux_autour" -> a.optString("quoi").let { what -> if (view("geo:0,0?q=" + Uri.encode(what))) done("Je montre sur la carte : $what.") else done("Aucune application de cartes n’a répondu.", false) }
                "position" -> whereabouts.find().let { if (it != null) done("Tu es à ${it.label}, ou tout près.") else done(if (whereabouts.off) "La localisation est coupée dans Android." else "Android ne donne pas de position pour l’instant.", false) }
                "presse_papiers" -> copied().let { if (it == null) done("Rien n’est copié.", false) else done(it) }
                "musique_en_cours" -> done(playing())
                "appeler" -> { val (number, note) = number(a.optString("qui")); if (number == null) done(note, false) else { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); done("$note est prêt à être appelé : touche le bouton vert.") } }
                "contact" -> contacts(a.optString("nom")).let { found -> if (found.isEmpty()) done("Aucun contact « ${a.optString("nom")} ».", false) else done(found.joinToString("\n") { "- ${it.first} : ${it.second}" }) }
                "agenda" -> done(calendar(a.optString("debut"), a.optInt("jours", 1).coerceIn(1, 60)))
                "notifications" -> done(Inbox.read(context, a.optString("application")))
                "liste" -> done(lists(a.optString("action").fold(), listName(a.optString("liste")), a.optString("element")))
                "etat" -> done(health())
                "reglages" -> done(settings(a.optString("page").fold()))
                else -> done("Outil inconnu.", false)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (e: Exception) { done(if (e is SecurityException) "Android a refusé. Vérifie l’autorisation dans les réglages." else e.message?.takeIf { e is IllegalStateException } ?: "Le téléphone n’a pas pu le faire.", false) }
    }

    private fun torch(on: Boolean) {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras?.cameraIdList?.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: error("Ce téléphone n’a pas de lampe.")
        cameras.setTorchMode(id, on)
    }
    private fun volume(raw: String): String {
        val audio = context.getSystemService(AudioManager::class.java)
        val top = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val value = raw.toDoubleOrNull()?.toInt() ?: error("Donne-moi un volume entre 0 et 100.")
        val percent = (if (raw.startsWith("+") || raw.startsWith("-")) audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / top + value else value).coerceIn(0, 100)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(percent * top / 100f), AudioManager.FLAG_SHOW_UI)
        return if (percent == 0) "Son coupé." else "Volume à $percent %."
    }
    private fun ringer(mode: String): Pair<String, Boolean> {
        val audio = context.getSystemService(AudioManager::class.java)
        // Android réserve le silence complet aux applications autorisées à gérer « Ne pas déranger ».
        if (mode == "silence" && context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == false) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Android demande ton accord : active Groak dans cette liste, puis redemande-moi le silence." to false
        }
        audio.ringerMode = when (mode) { "silence" -> AudioManager.RINGER_MODE_SILENT; "vibreur" -> AudioManager.RINGER_MODE_VIBRATE; else -> AudioManager.RINGER_MODE_NORMAL }
        return (if (mode == "silence") "Téléphone en silencieux." else if (mode == "vibreur") "Téléphone en vibreur." else "Sonnerie activée.") to true
    }
    private fun music(action: String, title: String): Pair<String, Boolean> {
        if (action == "chercher" || title.isNotBlank() && action == "lecture") {
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*").putExtra(android.app.SearchManager.QUERY, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (runCatching { context.startActivity(intent) }.isSuccess) "Je lance « $title » dans ton application de musique." to true else "Aucune application de musique n’accepte cette demande." to false
        }
        val key = when (action) { "suivant" -> KeyEvent.KEYCODE_MEDIA_NEXT; "precedent" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE; else -> KeyEvent.KEYCODE_MEDIA_PLAY }
        val audio = context.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)); audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return when (action) { "suivant" -> "Morceau suivant."; "precedent" -> "Morceau précédent."; "pause" -> "Musique en pause."; else -> "Lecture relancée." } to true
    }
    internal fun findApp(name: String): Pair<String, ComponentName>? {
        val wanted = name.fold().replace("-", " ").trim().removePrefix("l'").removePrefix("la ").removePrefix("le ")
        if (wanted.length < 2) return null
        val all = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(context.packageManager).toString() to ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        fun String.key() = fold().replace("-", " ")
        val found = all.firstOrNull { it.first.key() == wanted } ?: all.firstOrNull { it.first.key().replace(" ", "") == wanted.replace(" ", "") }
            ?: all.filter { it.first.key().startsWith("$wanted ") }.minByOrNull { it.first.length } ?: all.filter { wanted.length > 3 && " $wanted" in " " + it.first.key() }.minByOrNull { it.first.length }
        return found ?: known[wanted]?.let { action -> context.packageManager.resolveActivity(Intent(action), 0)?.takeIf { it.activityInfo.packageName != "android" }?.let { it.loadLabel(context.packageManager).toString() to ComponentName(it.activityInfo.packageName, it.activityInfo.name) } }
    }
    private val known = mapOf("appareil photo" to MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, "camera" to MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, "photo" to MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)

    private fun view(address: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    private fun isNumber(text: String) = Regex("[+\\d][\\d .()-]{1,20}").matches(text.trim())
    /** Numéro à composer et nom affiché, ou l’explication si le contact est introuvable ou ambigu. */
    private fun number(who: String): Pair<String?, String> {
        if (isNumber(who)) return who.filter { it.isDigit() || it == '+' } to who.trim()
        val found = contacts(who)
        val names = found.map { it.first }.distinct()
        val exact = names.firstOrNull { it.fold() == who.fold() } ?: names.singleOrNull()
        return when {
            found.isEmpty() -> null to "Je ne trouve pas « $who » dans tes contacts."
            exact == null -> null to "Plusieurs contacts correspondent : ${names.take(6).joinToString(", ")}. Lequel ?"
            else -> found.first { it.first == exact }.second to exact
        }
    }
    private fun contacts(name: String): List<Pair<String, String>> {
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI.buildUpon().appendPath(name.trim()).build()
        val fields = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        return context.contentResolver.query(phone, fields, null, null, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY + " DESC")?.use { c ->
            buildList { while (c.moveToNext() && size < 30) add((c.getString(0) ?: continue) to (c.getString(1) ?: continue)) }
        }.orEmpty().distinctBy { it.first to it.second.filter(Char::isDigit).takeLast(9) }.take(12)
    }
    private fun calendar(from: String, days: Int): String {
        val start = time(from) ?: error("Pour quel jour ?")
        val day = Calendar.getInstance().apply { timeInMillis = start; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val begin = day.timeInMillis
        val end = day.apply { add(Calendar.DATE, days) }.timeInMillis
        val fields = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION)
        // Les journées entières sont enregistrées en temps universel : la marge évite d’en perdre une, le filtre d’en ajouter.
        val events = CalendarContract.Instances.query(context.contentResolver, fields, begin - 86_400_000L, end + 86_400_000L)?.use { c ->
            buildList { while (c.moveToNext()) {
                val all = c.getInt(3) == 1
                fun local(at: Long) = if (all) at - TimeZone.getDefault().getOffset(at) else at
                val a = local(c.getLong(1)); val b = local(c.getLong(2))
                if (a < end && b > begin) add(Triple(maxOf(a, begin), all, Triple(c.getString(0).orEmpty().ifBlank { "Sans titre" }, a to b, c.getString(4).orEmpty())))
            } }
        }.orEmpty().distinct().sortedWith(compareBy({ dayKey(it.first) }, { !it.second }, { it.first }))
        val head = SimpleDateFormat("EEEE d MMMM", Locale.FRANCE)
        if (events.isEmpty()) return if (days == 1) "Rien dans ton agenda ${head.format(Date(begin))}." else "Rien dans ton agenda du ${head.format(Date(begin))} au ${head.format(Date(end - 3_600_000L))}."
        val clock = SimpleDateFormat("H:mm", Locale.FRANCE)
        return events.take(40).groupBy { dayKey(it.first) }.values.joinToString("\n") { group ->
            "**" + head.format(Date(group[0].first)).replaceFirstChar(Char::uppercase) + "**\n" + group.joinToString("\n") { (_, all, e) -> "- " + (if (all) "Toute la journée" else clock.format(Date(e.second.first)).replace(":", " h ") + " – " + clock.format(Date(e.second.second)).replace(":", " h ")) + " : " + e.first.take(120) + if (e.third.isBlank()) "" else ", " + e.third.take(90).replace('\n', ' ') }
        }
    }
    private fun dayKey(at: Long) = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date(at))

    @Synchronized private fun lists(action: String, name: String, item: String): String {
        val all = vault.read("lists")?.let { JSONObject(String(it)) } ?: JSONObject()
        val key = all.keys().asSequence().firstOrNull { it.fold() == name.fold() } ?: name
        val now = all.optJSONArray(key).let { a -> if (a == null) emptyList() else (0 until a.length()).map(a::getString) }
        val items = item.split(Regex("\\s*,\\s*|\\s+et\\s+")).map { it.trim().replaceFirst(Regex("(?i)^(?:du |de la |de l['’]|des )"), "").take(80) }.filter { it.isNotEmpty() }.map { it.replaceFirstChar(Char::uppercase) }
        val next = when (action) {
            "ajouter" -> { check(items.isNotEmpty()) { "Qu’est-ce que j’ajoute ?" }; (now + items).distinctBy { it.fold() }.take(200) }
            "retirer" -> { check(items.isNotEmpty()) { "Qu’est-ce que je retire ?" }; now.filterNot { old -> items.any { it.fold() == old.fold() || it.length > 3 && it.fold() in old.fold() } } }
            "vider" -> emptyList()
            else -> now
        }
        if (action == "retirer" && next.size == now.size) return "« $item » n’est pas dans la liste $key."
        if (next != now) { if (next.isEmpty()) all.remove(key) else all.put(key, JSONArray(next)); vault.write("lists", all.toString().toByteArray()) }
        if (next.isEmpty()) return if (action == "lire") "Ta liste $key est vide." else "Liste $key vidée."
        return "**Liste $key** (${next.size})\n" + next.joinToString("\n") { "- $it" }
    }
    /** Android ne le donne qu’à l’application affichée, et le signale à l’écran. */
    suspend fun copied(): String? = withContext(Dispatchers.Main) {
        runCatching { context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()?.trim()?.take(20_000)?.takeIf { it.isNotEmpty() }
    }
    private fun playing(): String {
        val sessions = context.getSystemService(android.media.session.MediaSessionManager::class.java)?.getActiveSessions(ComponentName(context, Inbox::class.java)).orEmpty()
        val now = sessions.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING } ?: return "Aucune musique en cours."
        val title = now.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE); val artist = now.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
        return if (title.isNullOrBlank()) "Quelque chose joue, mais l’application ne dit pas quoi." else "C’est « $title »" + (if (artist.isNullOrBlank()) "" else ", de $artist") + "."
    }
    private fun network(): String {
        val manager = context.getSystemService(android.net.ConnectivityManager::class.java)
        val now = manager?.getNetworkCapabilities(manager.activeNetwork ?: return " Pas de réseau.") ?: return " Pas de réseau."
        return if (now.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) " Connecté en Wi-Fi." else if (now.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) " Connecté en réseau mobile." else " Connecté."
    }
    private fun health(): String {
        val battery = context.getSystemService(BatteryManager::class.java)
        val free = StatFs(context.filesDir.path).let { it.availableBytes to it.totalBytes }
        val charge = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
        val left = if (android.os.Build.VERSION.SDK_INT >= 28 && battery?.isCharging == true) battery.computeChargeTimeRemaining().takeIf { it > 60_000 }?.let { " Pleine dans environ ${spell((it / 60_000 * 60).toInt())}." }.orEmpty() else ""
        return "Batterie à $charge %" + (if (battery?.isCharging == true) ", en charge." else ".") + left + " ${free.first / 1_000_000_000} Go libres sur ${free.second / 1_000_000_000}." + network() +
            when (context.getSystemService(AudioManager::class.java)?.ringerMode) { AudioManager.RINGER_MODE_SILENT -> " En silencieux."; AudioManager.RINGER_MODE_VIBRATE -> " En vibreur."; else -> "" }
    }
    private fun settings(page: String): String {
        val (action, name) = when {
            "wi" in page && "fi" in page -> Settings.ACTION_WIFI_SETTINGS to "du Wi-Fi"
            "blue" in page -> Settings.ACTION_BLUETOOTH_SETTINGS to "du Bluetooth"
            "son" == page -> Settings.ACTION_SOUND_SETTINGS to "du son"
            "ecran" in page || "lumin" in page -> Settings.ACTION_DISPLAY_SETTINGS to "de l’écran"
            "batterie" in page -> Intent.ACTION_POWER_USAGE_SUMMARY to "de la batterie"
            "avion" in page -> Settings.ACTION_AIRPLANE_MODE_SETTINGS to "du mode avion"
            "donnees" in page -> Settings.ACTION_DATA_ROAMING_SETTINGS to "des données mobiles"
            "local" in page || "gps" in page -> Settings.ACTION_LOCATION_SOURCE_SETTINGS to "de la localisation"
            "nfc" in page -> Settings.ACTION_NFC_SETTINGS to "du NFC"
            else -> Settings.ACTION_SETTINGS to "du téléphone"
        }
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "J’ouvre les réglages $name. Android ne laisse pas une application les changer à ta place."
    }
}

/** Date écrite par le modèle : 2026-12-28T09:30, 2026-12-28 09:30, 2026-12-28, ou « demain » malgré la consigne. */
internal fun time(raw: String): Long? {
    val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})(?:[T ](\\d{1,2})[:h](\\d{2}))?").find(raw) ?: return moment(raw.replace('’', '\''), System.currentTimeMillis())?.at
    val (y, mo, d) = m.destructured
    return runCatching { Calendar.getInstance().apply { isLenient = false; clear(); set(y.toInt(), mo.toInt() - 1, d.toInt(), m.groupValues[4].toIntOrNull() ?: 9, m.groupValues[5].toIntOrNull() ?: 0) }.timeInMillis }.getOrNull()
}

/** Lit les notifications affichées, seulement quand on le demande. Rien n’est enregistré. */
class Inbox : NotificationListenerService() {
    override fun onListenerConnected() { live = this }
    override fun onListenerDisconnected() { live = null }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }
    companion object {
        @Volatile private var live: Inbox? = null
        internal fun read(context: Context, app: String): String {
            // Android peut avoir débranché le service : on lui demande de le rebrancher.
            if (live == null) { requestRebind(ComponentName(context, Inbox::class.java)); for (i in 0 until 20) { if (live != null) break; Thread.sleep(100) } }
            val service = live ?: error("Android n’a pas encore ouvert l’accès aux notifications. Réessaie dans un instant.")
            return told(service.activeNotifications.orEmpty().sortedByDescending { it.postTime }.filter { it.packageName != context.packageName && it.notification.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_GROUP_SUMMARY) == 0 }.mapNotNull { n ->
                val name = runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(n.packageName, 0)).toString() } }.getOrDefault(n.packageName.substringAfterLast('.'))
                val x = n.notification.extras
                val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                if (title.isBlank() && text.isBlank()) null else Triple(name, title, text)
            }.filter { app.isBlank() || app.fold() in it.first.fold() || it.first.fold() in app.fold() })
        }
        internal fun told(all: List<Triple<String, String, String>>): String = if (all.isEmpty()) "Aucune notification en attente." else
            all.distinct().take(25).groupBy { it.first }.entries.joinToString("\n") { (name, list) -> "**$name**\n" + list.joinToString("\n") { (_, title, text) -> "- " + listOf(title, text).filter { it.isNotBlank() }.distinct().joinToString(" : ").replace(Regex("\\s+"), " ").take(260) } }
    }
}
