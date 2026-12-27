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

/** [thermal] suit l’échelle Android, de 0 (normal) à 6 (arrêt imminent). [degrees] est la température de la batterie, 0 si elle est inconnue. */
data class Vitals(val thermal: Int = 0, val battery: Int = 100, val charging: Boolean = false, val saver: Boolean = false, val degrees: Float = 0f) {
    /**
     * Chaleur réelle, sur la même échelle. Android annonce « modéré » dès que la puce se bride un peu, souvent sans que le téléphone soit chaud :
     * les niveaux 2 et 3 doivent être confirmés par la batterie. À partir de 4, Android a toujours raison.
     */
    val heat: Int get() = when {
        degrees <= 0f || thermal >= 4 -> thermal
        degrees >= 46f -> maxOf(thermal, 3)
        degrees >= 42f -> maxOf(thermal, 2)
        thermal == 3 -> if (degrees >= 39f) 3 else 2
        else -> minOf(thermal, 1)
    }
    val warmth: String get() = (if (degrees > 0f) "${Math.round(degrees)} °C · " else "") + when (heat) { 0, 1 -> "Normale"; 2 -> "Tiède"; 3 -> "Élevée"; else -> "Critique" }
}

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
        vitals.heat >= 4 -> Pace(2, 192, background = false, smooth = false, allowed = false,
            notice = "Ton téléphone est trop chaud. Minot fait une pause le temps qu’il refroidisse.")
        vitals.heat == 3 -> Pace(2, 320, background = false, smooth = false,
            notice = "Téléphone chaud : réponses plus courtes pour le laisser refroidir.")
        // Tiède : un cœur de moins et rien en arrière-plan. La qualité des réponses ne change pas.
        vitals.heat == 2 -> Pace((full - 1).coerceAtLeast(2), 1536, background = false, smooth = true)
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
    /** Cœurs à utiliser : la valeur mesurée [tuned] quand le téléphone est frais, sinon l’allure prudente. */
    fun threads(tuned: Int): Int = pace.threads.let { if (tuned > 0 && it >= paceFor(Vitals(), cores).threads) tuned.coerceAtMost(cores) else if (tuned > 0) minOf(it, tuned) else it }
    /** Nombres de cœurs à comparer. */
    val threadChoices: List<Int> get() = paceFor(Vitals(), cores).threads.let { listOf(it, it - 2, cores) }.filter { it in 2..8 && it <= cores }.distinct()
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
            degrees = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0).let { if (it in 1..900) it / 10f else before.degrees },
            saver = power?.isPowerSaveMode == true,
        )
    }
}
