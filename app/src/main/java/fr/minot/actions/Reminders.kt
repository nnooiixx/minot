package fr.minot.actions

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.minot.MainActivity
import fr.minot.MinotApplication
import fr.minot.R
import fr.minot.memory.Vault
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Reminder(val id: Long, val at: Long, val text: String)

/** Rappels chiffrés. L’alarme d’Android ne contient qu’un numéro, jamais le texte. */
class Reminders(private val context: Context, private val vault: Vault) {
    private val mutable = MutableStateFlow<List<Reminder>>(emptyList())
    val list = mutable.asStateFlow()
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private var loaded = false

    /** Sans cette autorisation, Android peut décaler un rappel de plusieurs minutes. */
    val exact get() = Build.VERSION.SDK_INT < 31 || alarms?.canScheduleExactAlarms() == true

    @Synchronized fun load() {
        if (loaded) return
        val raw = vault.read(FILE)
        if (raw != null) mutable.value = decode(String(raw))
        loaded = true
    }
    @Synchronized fun add(at: Long, text: String): Reminder {
        load()
        val reminder = Reminder(maxOf(System.currentTimeMillis(), (mutable.value.maxOfOrNull { it.id } ?: 0) + 1), at, text.take(240))
        save(mutable.value + reminder)
        schedule(reminder)
        return reminder
    }
    @Synchronized fun remove(id: Long) {
        load()
        alarms?.cancel(pending(id))
        save(mutable.value.filterNot { it.id == id })
    }
    @Synchronized fun merge(raw: String) {
        load()
        val known = mutable.value.map { it.id }.toSet()
        val fresh = decode(raw).filter { it.id !in known && it.at > System.currentTimeMillis() }
        save(mutable.value + fresh)
        fresh.forEach(::schedule)
    }
    /** Android oublie les alarmes au redémarrage. Un rappel manqué est affiché aussitôt. */
    @Synchronized fun rearm() { load(); mutable.value.forEach(::schedule) }
    @Synchronized fun fire(id: Long) {
        load()
        val reminder = mutable.value.firstOrNull { it.id == id } ?: return
        notify(reminder)
        save(mutable.value.filterNot { it.id == id })
    }

    private fun save(items: List<Reminder>) {
        val sorted = items.sortedBy { it.at }.take(200)
        vault.write(FILE, JSONArray(sorted.map { JSONObject().put("id", it.id).put("at", it.at).put("text", it.text) }).toString().toByteArray())
        mutable.value = sorted
    }
    private fun decode(raw: String) = JSONArray(raw).let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Reminder(it.getLong("id"), it.getLong("at"), it.getString("text")) } } }
    private fun pending(id: Long) = PendingIntent.getBroadcast(context, id.hashCode(), Intent(context, ReminderReceiver::class.java).setAction(FIRE).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun schedule(reminder: Reminder) {
        val manager = alarms ?: return
        try {
            if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, pending(reminder.id))
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, pending(reminder.id))
        } catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.at, pending(reminder.id)) }
    }
    @android.annotation.SuppressLint("MissingPermission")
    private fun notify(reminder: Reminder) {
        val manager = NotificationManagerCompat.from(context)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rappels", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        fun build(text: String) = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notice).setContentTitle("Rappel de Groak").setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
        // L’écran verrouillé n’affiche pas le contenu si Android est réglé pour le masquer.
        val notice = build(reminder.text).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(build("Contenu masqué").build()).build()
        runCatching { manager.notify("reminder", reminder.id.hashCode(), notice) }
    }
    companion object { internal const val FILE = "reminders"; internal const val FIRE = "fr.minot.action.REMIND"; private const val CHANNEL = "reminders" }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? MinotApplication ?: return
        val done = goAsync()
        app.scope.launch(Dispatchers.IO) {
            try { runCatching { if (intent.action == Reminders.FIRE) app.reminders.fire(intent.getLongExtra("id", 0)) else app.reminders.rearm() } }
            finally { done?.finish() }
        }
    }
}
