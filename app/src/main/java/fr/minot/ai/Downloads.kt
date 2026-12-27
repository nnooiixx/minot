package fr.minot.ai

import android.app.*
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import fr.minot.MainActivity
import fr.minot.MinotApplication
import fr.minot.R
import fr.minot.memory.Secrets
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class Transfer(
    val model: AiModel, val bytes: Long = 0, val running: Boolean = true, val waiting: Boolean = false,
    val done: Boolean = false, val error: String? = null,
)

/** Attente avant un nouvel essai : 3, 6, 12… 60 secondes. */
internal fun retryDelay(attempt: Int): Long = (3_000L shl attempt.coerceIn(0, 5)).coerceAtMost(60_000L)

/** Téléchargements indépendants de l’écran. Ils survivent à la fermeture de Minot et aux coupures de réseau. */
class Downloads(private val app: MinotApplication, private val fetch: suspend (AiModel, (Long) -> Unit) -> Unit = { model, progress ->
    ModelDownloader { app.secrets.get(Secrets.HUGGING_FACE) }.download(model, app.modelManager.file(model)) { progress(it.downloadedBytes) }
}, private val wait: suspend (Int) -> Unit = { delay(retryDelay(it)) }) {
    private val saved = app.getSharedPreferences("minot_downloads", Context.MODE_PRIVATE)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val mutable = MutableStateFlow<Map<String, Transfer>>(emptyMap())
    val state = mutable.asStateFlow()

    fun start(model: AiModel) {
        begin(model, !unmetered())
        MinotModelCatalog.helpersOf(model).filterNot(app.modelManager::isDownloaded).forEach { begin(it, !unmetered()) }
    }

    @Synchronized private fun begin(model: AiModel, mobile: Boolean) {
        if (jobs[model.id]?.isActive == true) return
        saved.edit { putBoolean(model.id, mobile) }
        set(Transfer(model, app.modelManager.partialSize(model)))
        jobs[model.id] = app.scope.launch { run(model, mobile) }
        // Refusé si Minot n’est pas à l’écran : le téléchargement continue alors tant qu’Android le permet.
        runCatching { ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java)) }
    }

    private suspend fun run(model: AiModel, mobile: Boolean) {
        var attempt = 0
        var best = -1L
        var alive = SystemClock.elapsedRealtime()
        while (true) {
            try {
                if (!mobile && online() && !unmetered()) throw IOException("Wi-Fi absent")
                var shown = -1L
                fetch(model) { bytes ->
                    if (bytes > best) { best = bytes; alive = SystemClock.elapsedRealtime(); attempt = 0 }
                    val step = bytes * 200 / model.sizeBytes.coerceAtLeast(1)
                    if (step != shown) { shown = step; set(Transfer(model, bytes)) }
                }
                saved.edit { remove(model.id) }
                set(Transfer(model, model.sizeBytes, running = false, done = true))
                return
            } catch (stop: CancellationException) {
                set(Transfer(model, app.modelManager.partialSize(model), running = false))
                throw stop
            } catch (error: Exception) {
                val bytes = app.modelManager.partialSize(model)
                val hopeless = error !is IOException || error is DownloadRefused || SystemClock.elapsedRealtime() - alive > PATIENCE
                if (hopeless) {
                    if (error is DownloadRefused) saved.edit { remove(model.id) }
                    set(Transfer(model, bytes, running = false, error = if (error is DownloadRefused) error.message else "Connexion absente trop longtemps. Touche « Reprendre »."))
                    return
                }
                set(Transfer(model, bytes, waiting = true))
                wait(attempt++)
            }
        }
    }

    fun pause(id: String) { for (one in listOf(id, "$id-vue", "$id-elan")) { saved.edit { remove(one) }; jobs[one]?.cancel() } }
    fun pauseAll() = jobs.keys.forEach(::pause)
    fun forget(id: String) = mutable.update { it - id }

    /** Reprend ce qu’Android a interrompu. Une mise en pause volontaire reste en pause. */
    fun resume() {
        saved.all.forEach { (id, mobile) -> app.modelManager.models.firstOrNull { it.id == id }?.let { begin(it, mobile == true) } }
    }

    /** Ajoute l’accélération aux modèles 128k installés avant elle : 60 Mo, en Wi-Fi seulement. */
    fun boost() {
        if (!unmetered()) return
        app.modelManager.models.filter { it.long && it.role == ModelRole.CONVERSATION && app.modelManager.isDownloaded(it) }
            .mapNotNull(MinotModelCatalog::boostOf).filterNot(app.modelManager::isDownloaded).forEach { begin(it, false) }
    }

    private fun set(transfer: Transfer) = mutable.update { it + (transfer.model.id to transfer) }
    private val network get() = app.getSystemService(ConnectivityManager::class.java)
    private fun capable(what: Int) = runCatching { network?.getNetworkCapabilities(network?.activeNetwork)?.hasCapability(what) == true }.getOrDefault(false)
    private fun online() = capable(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    private fun unmetered() = capable(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

    private companion object { const val PATIENCE = 30 * 60 * 1000L }
}

/** Garde Minot actif pendant un téléchargement, avec une notification visible. */
class DownloadService : Service() {
    private val scope = MainScope()
    private var lock: PowerManager.WakeLock? = null
    private val downloads get() = (application as MinotApplication).downloads

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).let {
            if (android.os.Build.VERSION.SDK_INT >= 26) it.createNotificationChannel(NotificationChannel(CHANNEL, "Téléchargements", NotificationManager.IMPORTANCE_LOW))
        }
        show(emptyList())
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "minot:download").apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
        scope.launch {
            downloads.state.map { all -> all.values.filter { it.running } }.distinctUntilChanged().conflate().collect { active ->
                if (active.isEmpty()) stopSelf() else { show(active); delay(700) }
            }
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PAUSE) downloads.pauseAll()
        return START_NOT_STICKY
    }
    /** Android limite ces services à six heures par jour. Le fichier partiel est conservé. */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() {
        scope.cancel()
        lock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun show(active: List<Transfer>) {
        val total = active.sumOf { it.model.sizeBytes }.coerceAtLeast(1)
        val percent = (active.sumOf { it.bytes } * 100 / total).toInt()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val notice = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notice).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentTitle(when (active.size) { 0 -> "Téléchargement"; 1 -> active[0].model.name; else -> "${active.size} modèles" })
            .setContentText(if (active.isNotEmpty() && active.all { it.waiting }) "En attente du réseau" else "$percent %")
            .setProgress(100, percent, active.isEmpty()).addAction(0, "Mettre en pause", pause).build()
        runCatching { ServiceCompat.startForeground(this, 41, notice, if (android.os.Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0) }
            .onFailure { stopSelf() }
    }
    private companion object { const val CHANNEL = "downloads"; const val PAUSE = "fr.minot.action.PAUSE_DOWNLOADS" }
}
