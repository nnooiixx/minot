package fr.minot.ai

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import fr.minot.MainActivity
import fr.minot.R

/** Lecture longue en cours : elle continue si l’écran s’éteint ou si tu changes d’application. */
object Reading {
    @Volatile internal var percent = -1
        private set
    @Volatile internal var service: ReadingService? = null

    fun show(context: Context, value: Int) {
        val before = percent
        percent = value
        // Android refuse ce démarrage depuis l’arrière-plan : la lecture continue alors tant que Minot est ouvert.
        if (before < 0) runCatching { ContextCompat.startForegroundService(context, Intent(context, ReadingService::class.java)) }
        else if (before != value) service?.show()
    }
    fun hide(context: Context) {
        if (percent < 0) return
        percent = -1
        // Un service tout juste demandé doit d’abord s’afficher : il s’arrête alors de lui-même.
        service?.stopSelf()
    }
}

class ReadingService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Longues lectures", NotificationManager.IMPORTANCE_LOW))
        Reading.service = this
        show()
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "minot:reading").apply { setReferenceCounted(false); acquire(2 * 60 * 60 * 1000L) }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int { show(); if (Reading.percent < 0) stopSelf(); return START_NOT_STICKY }
    override fun onDestroy() {
        if (Reading.service === this) Reading.service = null
        lock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
    fun show() {
        val percent = Reading.percent.coerceAtLeast(0)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val notice = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notice).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentTitle("Minot lit ton texte").setContentText("$percent %").setProgress(100, percent, false).build()
        runCatching { ServiceCompat.startForeground(this, 43, notice, if (Build.VERSION.SDK_INT >= 34) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0) }.onFailure { stopSelf() }
    }
    private companion object { const val CHANNEL = "reading" }
}
