package fr.minot.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import androidx.core.app.NotificationManagerCompat

/** Exécute une action acceptée et dit exactement ce qui a été fait. */
class Performer(private val context: Context, private val reminders: Reminders) {
    fun run(action: PhoneAction): String = when (action) {
        is PhoneAction.Timer -> launch(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, action.seconds).putExtra(AlarmClock.EXTRA_MESSAGE, "Minot").putExtra(AlarmClock.EXTRA_SKIP_UI, true),
            "Minuteur de ${spell(action.seconds)} transmis à l’Horloge.", "Aucune application Horloge compatible n’a répondu.")
        is PhoneAction.Alarm -> launch(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, action.hour).putExtra(AlarmClock.EXTRA_MINUTES, action.minute).putExtra(AlarmClock.EXTRA_MESSAGE, "Minot").putExtra(AlarmClock.EXTRA_SKIP_UI, true),
            "Réveil demandé à l’Horloge pour ${spell(action.at)}.", "Aucune application Horloge compatible n’a répondu.")
        is PhoneAction.Remind -> {
            reminders.add(action.at, action.text)
            "C’est noté : « ${action.text} », ${spell(action.at)}." + when {
                !NotificationManagerCompat.from(context).areNotificationsEnabled() -> " Attention, les notifications de Minot sont désactivées : autorise-les dans Android pour voir ce rappel."
                !reminders.exact -> " Android peut le décaler de quelques minutes. Pour l’heure exacte, va dans Mémoire → Rappels."
                else -> ""
            }
        }
        is PhoneAction.Event -> launch(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).putExtra(CalendarContract.Events.TITLE, action.title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, action.at).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, action.at + 3_600_000L).putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, action.allDay),
            "« ${action.title} » est prêt dans ton agenda pour ${spell(action.at, !action.allDay)}. Vérifie et enregistre.", "Aucune application d’agenda n’a répondu.")
        is PhoneAction.Message -> launch(if (action.mail) Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_TEXT, action.body)
                else Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + action.to?.filter { it.isDigit() || it == '+' }?.takeIf { it.length > 2 }.orEmpty())).putExtra("sms_body", action.body),
            "Brouillon prêt : « ${action.body} ». Vérifie le destinataire et envoie-le toi-même.", "Aucune application n’accepte ce brouillon. Copie-le : « ${action.body} »")
        is PhoneAction.Reply -> action.text
    }
    private fun launch(intent: Intent, done: String, failed: String): String =
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) done else failed
}
