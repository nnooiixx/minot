package fr.minot.ai

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import fr.minot.MainActivity
import fr.minot.MinotApplication
import fr.minot.R
import kotlinx.coroutines.*

/**
 * Relit chaque jour la liste publique des modèles. Seule cette liste est demandée à Hugging Face :
 * le classement se fait ensuite sur le téléphone, avec ses propres caractéristiques.
 */
class CatalogWatch : JobService() {
    private var job: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as? MinotApplication ?: return false
        job = app.scope.launch {
            try { withTimeoutOrNull(120_000) { app.modelManager.refreshCatalog(); find(app)?.let { announce(app, it) } } } catch (stop: CancellationException) { throw stop } catch (_: Exception) {}
            jobFinished(params, false)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { job?.cancel(); return false }

    companion object {
        private const val ID = 51
        private const val CHANNEL = "catalog"
        const val OPEN = "fr.minot.action.DETECTOR"
        private fun saved(context: Context) = context.getSharedPreferences("minot_detector", Context.MODE_PRIVATE)

        fun plan(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (!on) { scheduler.cancel(ID); return }
            if (scheduler.allPendingJobs.any { it.id == ID }) return
            runCatching { scheduler.schedule(JobInfo.Builder(ID, ComponentName(context, CatalogWatch::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setRequiresBatteryNotLow().setPeriodic(24 * 3_600_000L).build()) }
        }
        @SuppressLint("ObsoleteSdkInt")
        private fun JobInfo.Builder.setRequiresBatteryNotLow() = if (Build.VERSION.SDK_INT >= 26) setRequiresBatteryNotLow(true) else this

        /** Meilleur modèle que ce qui est installé, ou null. Une proposition écartée ne revient pas. */
        fun find(app: MinotApplication): Advice? {
            val phone = Phone.of(app); val trials = app.trials.all(); val installed = app.modelManager::isDownloaded
            // Rien n’est installé : l’accueil guide déjà le premier choix.
            return listOf(Need.CHAT, Need.VISION, Need.LISTEN).filter { need -> app.modelManager.models.any { it.role == (if (need == Need.LISTEN) ModelRole.TRANSCRIPTION else ModelRole.CONVERSATION) && installed(it) } }
                .firstNotNullOfOrNull { need -> Detector.upgrade(Detector.rank(app.modelManager.models, phone, trials, need, installed), installed)?.takeIf { !saved(app).getBoolean("no:${it.model.id}", false) } }
        }
        fun dismiss(context: Context, id: String) = saved(context).edit { putBoolean("no:$id", true) }

        /** Une seule notification par modèle. */
        internal fun announce(app: Context, advice: Advice) {
            val key = "told:${advice.model.id}"
            if (saved(app).getBoolean(key, false)) return
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "Nouveaux modèles", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(app, 5, Intent(app, MainActivity::class.java).setAction(OPEN).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
            manager.notify(ID, NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notice).setContentTitle("Un meilleur modèle pour ton téléphone")
                .setContentText(advice.model.name + " · " + advice.need.title.lowercase()).setContentIntent(open).setAutoCancel(true).build())
            saved(app).edit { putBoolean(key, true) }
        }
    }
}
