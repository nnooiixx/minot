package fr.minot.ai

import android.content.Context
import android.os.Build
import androidx.core.content.edit

enum class Accelerator(val label: String) { NPU("NPU"), GPU("GPU"), CPU("CPU") }

/** Ordre d’essai des moteurs. Un paquet compilé pour un NPU ne contient pas de graphe CPU ou GPU. */
internal fun acceleratorPlan(
    npuPackage: Boolean,
    gpuSupported: Boolean,
    preferred: Accelerator?,
    blocked: Set<Accelerator>,
): List<Accelerator> {
    if (npuPackage) return listOf(Accelerator.NPU)
    val order = buildList {
        if (preferred != Accelerator.CPU && gpuSupported) add(Accelerator.GPU)
        add(Accelerator.CPU)
    }
    return order.filter { it == Accelerator.CPU || it !in blocked }
}

/** Nom de la puce, par exemple « SM8750 » sur un Galaxy S25. */
fun deviceSoc(): String? = if (Build.VERSION.SDK_INT >= 31) {
    Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }?.uppercase()?.substringBefore('-')
} else null

/**
 * Un pilote GPU défaillant tue le processus sans exception. Une marque est donc écrite sur le disque
 * avant chaque initialisation. Si elle existe encore au prochain lancement, le moteur est écarté.
 */
class AcceleratorStore(context: Context) {
    private val preferences = context.getSharedPreferences("minot_accelerator", Context.MODE_PRIVATE)

    init {
        preferences.getString(PENDING, null)?.let { crashed ->
            preferences.edit(commit = true) {
                putStringSet(BLOCKED, blockedKeys() + crashed)
                remove(PENDING)
            }
        }
    }

    var preferred: Accelerator?
        get() = preferences.getString(PREFERRED, null)?.let { name -> Accelerator.entries.firstOrNull { it.name == name } }
        set(value) = preferences.edit { if (value == null) remove(PREFERRED) else putString(PREFERRED, value.name) }

    fun fastest(modelId: String): Accelerator? =
        preferences.getString("fastest:$modelId", null)?.let { name -> Accelerator.entries.firstOrNull { it.name == name } }

    fun rememberFastest(modelId: String, accelerator: Accelerator) =
        preferences.edit { putString("fastest:$modelId", accelerator.name) }

    fun blocked(modelId: String): Set<Accelerator> =
        Accelerator.entries.filterTo(mutableSetOf()) { "$modelId:${it.name}" in blockedKeys() }

    fun block(modelId: String, accelerator: Accelerator) =
        preferences.edit { putStringSet(BLOCKED, blockedKeys() + "$modelId:${accelerator.name}") }

    fun unblockAll() = preferences.edit { remove(BLOCKED) }

    fun <T> guarded(modelId: String, accelerator: Accelerator, action: () -> T): T {
        if (accelerator == Accelerator.CPU) return action()
        preferences.edit(commit = true) { putString(PENDING, "$modelId:${accelerator.name}") }
        try {
            return action()
        } finally {
            preferences.edit(commit = true) { remove(PENDING) }
        }
    }

    private fun blockedKeys(): Set<String> = preferences.getStringSet(BLOCKED, null).orEmpty()

    private companion object {
        const val PENDING = "pending"
        const val BLOCKED = "blocked"
        const val PREFERRED = "preferred"
    }
}
