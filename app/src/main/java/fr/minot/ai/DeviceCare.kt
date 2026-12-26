package fr.minot.ai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** thermal suit l’échelle Android, de 0 (normal) à 6 (arrêt imminent). */
data class Vitals(val thermal: Int = 0, val battery: Int = 100, val charging: Boolean = false, val saver: Boolean = false)

data class Pace(
    val threads: Int,
    val maxOutputTokens: Int,
    /** Chargement anticipé et résumés en arrière-plan. */
    val background: Boolean,
    val smooth: Boolean,
    val allowed: Boolean = true,
    val notice: String? = null,
)

internal fun paceFor(vitals: Vitals, cores: Int): Pace {
    val full = (cores - 2).coerceIn(2, 6)
    val low = !vitals.charging && vitals.battery <= 15
    return when {
        vitals.thermal >= 4 -> Pace(2, 192, background = false, smooth = false, allowed = false,
            notice = "Ton téléphone est trop chaud. Minot fait une pause le temps qu’il refroidisse.")
        vitals.thermal == 3 -> Pace(2, 320, background = false, smooth = false,
            notice = "Téléphone chaud : réponses plus courtes pour le laisser refroidir.")
        vitals.thermal == 2 -> Pace((full - 1).coerceAtLeast(2), 768, background = false, smooth = false)
        low || vitals.saver -> Pace(2, 512, background = false, smooth = false,
            notice = if (low) "Batterie faible : Minot économise l’énergie." else null)
        else -> Pace(full, 1536, background = vitals.charging || vitals.battery > 30, smooth = true)
    }
}

class DeviceCare(private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val cores = Runtime.getRuntime().availableProcessors()
    private val mutable = MutableStateFlow(Vitals())
    val vitals: StateFlow<Vitals> = mutable.asStateFlow()
    val pace: Pace get() = paceFor(mutable.value, cores)

    init {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = read(intent)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)?.let(::read)
        if (Build.VERSION.SDK_INT >= 29) runCatching {
            power?.addThermalStatusListener(context.mainExecutor) { status -> mutable.value = mutable.value.copy(thermal = status) }
        }
    }

    private fun read(intent: Intent) {
        val before = mutable.value
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        mutable.value = before.copy(
            battery = if (scale > 0 && level >= 0) level * 100 / scale else before.battery,
            charging = if (intent.hasExtra(BatteryManager.EXTRA_PLUGGED)) intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 else before.charging,
            saver = power?.isPowerSaveMode == true,
        )
    }
}
