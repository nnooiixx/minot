package fr.minot.live

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import fr.minot.MainActivity
import fr.minot.R
import fr.minot.ui.*
import fr.minot.ui.theme.Bands

/** Notification en direct. Elle garde aussi Groak éveillé : une réponse continue si l’écran s’éteint ou si tu changes d’application. */
object Live {
    @Volatile internal var status: LiveStatus? = null
        private set
    @Volatile internal var service: LiveService? = null
    @Volatile internal var stop: (() -> Unit)? = null
    /** Groak est à l’écran : inutile de prévenir que la réponse est prête. */
    @Volatile var visible = false

    fun show(context: Context, next: LiveStatus, stop: () -> Unit) {
        val before = status
        status = next
        this.stop = stop
        // Android refuse ce démarrage depuis l’arrière-plan : la réponse continue alors tant que Groak est ouvert.
        if (before == null) runCatching { ContextCompat.startForegroundService(context, Intent(context, LiveService::class.java)) }
        else service?.show()
    }
    /** [answer] : texte à annoncer si l’application n’est plus à l’écran, vide pour ne rien montrer du contenu. */
    fun end(context: Context, answer: String?) {
        stop = null
        val was = status != null
        status = null
        // Un service tout juste demandé doit d’abord s’afficher : il s’arrête alors de lui-même.
        service?.stopSelf()
        if (was && answer != null && !visible) announce(context, answer)
    }
    fun seen(context: Context) = NotificationManagerCompat.from(context).cancel(READY)

    @android.annotation.SuppressLint("MissingPermission")
    private fun announce(context: Context, answer: String) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("ready", "Réponses prêtes", NotificationManager.IMPORTANCE_DEFAULT))
        fun build(text: String) = NotificationCompat.Builder(context, "ready").setSmallIcon(R.drawable.ic_notice).setColor(GREEN).setContentTitle("Groak t’a répondu").setContentText(text)
            .setLargeIcon(portrait(Mood.HAPPY, 1.4f)).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open(context)).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE)
        val notice = build(answer.ifBlank { "Discussion privée" }).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(build("Ouvre Groak pour lire la réponse.").build()).build()
        runCatching { manager.notify(READY, notice) }
    }
    internal fun open(context: Context): PendingIntent = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
    private const val READY = 44
    internal val GREEN = 0xFF17A04C.toInt()
}

/** La rainette dans son cadre de nuit, saisie à l’instant [t] de son mouvement. */
internal fun portrait(mood: Mood, t: Float, side: Int = 192): Bitmap {
    val image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0xFF0C1F14.toInt()
    canvas.drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), side * .2f, side * .2f, paint)
    paint.isAntiAlias = false
    canvas.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, side.toFloat(), side.toFloat(), side * .2f, side * .2f, android.graphics.Path.Direction.CW) })
    // Cinq bandes au sol, comme dans l’application.
    val band = side / 5f
    Bands.forEachIndexed { i, c -> paint.color = c.toArgb(); canvas.drawRect(i * band, side * .9f, (i + 1) * band, side * .96f, paint) }
    drawFrog(canvas, paint, mood, t, (side * .8f).toInt(), side * .1f, side * .1f)
    return image
}
private fun drawFrog(canvas: Canvas, paint: Paint, mood: Mood, t: Float, width: Int, left: Float, bottom: Float) {
    val pose = Pose()
    aim(mood, t, .3f + .3f * kotlin.math.sin(t * 9f), pose)
    val scale = (width / FROG_W).coerceAtLeast(1)
    val x0 = left + (width - FROG_W * scale) / 2f; val y0 = canvas.height - bottom - FROG_H * scale
    runs(frog(pose, t, mood), FROG_W) { x, y, n, c -> paint.color = c; canvas.drawRect(x0 + x * scale, y0 + y * scale, x0 + (x + n) * scale, y0 + (y + 1) * scale, paint) }
}
private fun tracker(mood: Mood, t: Float): Bitmap = Bitmap.createBitmap(FROG_W * 3, FROG_W * 3, Bitmap.Config.ARGB_8888).also { drawFrog(Canvas(it), Paint(), mood, t, it.width, 0f, 0f) }

internal fun liveNotice(context: Context, status: LiveStatus, t: Float, stop: PendingIntent, sdk: Int = Build.VERSION.SDK_INT): Notification {
    fun build(text: String, mood: Mood = status.mood) = NotificationCompat.Builder(context, LiveService.CHANNEL).setSmallIcon(R.drawable.ic_notice).setColor(Live.GREEN)
        .setContentTitle(status.title).setContentText(text).setContentIntent(Live.open(context)).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setLargeIcon(portrait(mood, t))
        // Pastille de la barre d’état et tête de volet, à partir d’Android 16.
        .setRequestPromotedOngoing(true).setShortCriticalText(status.chip).addAction(0, "Arrêter", stop)
        .apply {
            if (sdk >= 36) setStyle(NotificationCompat.ProgressStyle().setStyledByProgress(true).setProgress(status.position).setProgressTrackerIcon(IconCompat.createWithBitmap(tracker(mood, t)))
                .setProgressSegments(Stage.entries.map { NotificationCompat.ProgressStyle.Segment(100).setColor(Bands[(it.ordinal + 1).coerceAtMost(3)].toArgb()) }))
            else setProgress(500, status.position, false)
        }
    return build(status.text).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(build("Contenu masqué", status.stage.mood).build()).build()
}

class LiveService : Service() {
    private var lock: PowerManager.WakeLock? = null
    private val born = SystemClock.elapsedRealtime()
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Groak en direct", NotificationManager.IMPORTANCE_LOW))
        Live.service = this
        show()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "minot:live").apply { setReferenceCounted(false); acquire(2 * 60 * 60 * 1000L) }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        show()
        if (intent?.action == STOP) Live.stop?.invoke()
        if (Live.status == null) stopSelf()
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        if (Live.service === this) Live.service = null
        lock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
    fun show() {
        val status = Live.status ?: LiveStatus(Stage.WRITE, "Groak a fini", "", 100)
        val stop = PendingIntent.getService(this, 1, Intent(this, LiveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notice = liveNotice(this, status, (SystemClock.elapsedRealtime() - born) / 1000f, stop)
        runCatching { ServiceCompat.startForeground(this, 43, notice, if (Build.VERSION.SDK_INT >= 34) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0) }.onFailure { stopSelf() }
    }
    companion object { internal const val CHANNEL = "live"; private const val STOP = "fr.minot.live.STOP" }
}
