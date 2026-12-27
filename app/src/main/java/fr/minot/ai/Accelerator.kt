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
            // Une grande fenêtre est la première suspecte : on la réduit avant d’écarter le moteur.
            val size = preferences.getInt(PENDING_WINDOW, 0)
            preferences.edit(commit = true) {
                if (preferences.getBoolean(PENDING_FULL, false)) putString(precisionKey(crashed.substringBeforeLast(':')), Precision.LOOSE.name)
                else if (size > SMALL_WINDOW) putInt("window:" + crashed.substringBeforeLast(':'), (size / 2).coerceAtLeast(SMALL_WINDOW))
                else putStringSet(BLOCKED, blockedKeys() + crashed)
                remove(PENDING); remove(PENDING_WINDOW); remove(PENDING_FULL)
            }
        }
    }

    /** Plus grande fenêtre permise pour ce modèle après un échec, ou 0. */
    fun cap(modelId: String): Int = preferences.getInt("window:$modelId", 0)
    fun cap(modelId: String, tokens: Int) = preferences.edit { putInt("window:$modelId", tokens) }
    fun uncap() = preferences.edit { preferences.all.keys.filter { it.startsWith("window:") || it.startsWith("avoid:") }.forEach(::remove) }

    private fun avoidKey(modelId: String, route: String) = "avoid:${fr.minot.BuildConfig.VERSION_CODE}:$modelId:$route"
    /** Façons d’ouvrir un modèle long qui ont échoué. [lasting] : jusqu’à la prochaine version, sinon six heures. */
    fun avoid(modelId: String, route: String, label: String, why: String, lasting: Boolean) = preferences.edit(commit = true) {
        putLong(avoidKey(modelId, route), if (lasting) Long.MAX_VALUE else System.currentTimeMillis() + 6 * 3_600_000L)
        putString(INCIDENTS, journal(label, why))
    }
    /** Écarte plusieurs routes six heures, pour une seule raison. */
    fun avoid(modelId: String, routes: List<String>, label: String, why: String) = preferences.edit(commit = true) {
        routes.forEach { putLong(avoidKey(modelId, it), System.currentTimeMillis() + 6 * 3_600_000L) }
        putString(INCIDENTS, journal(label, why))
    }
    fun note(label: String, why: String) = preferences.edit(commit = true) { putString(INCIDENTS, journal(label, why)) }
    private fun journal(label: String, why: String) = (incidents() + (label + " : " + why.trim().take(700).ifEmpty { "sans explication" })).takeLast(5).joinToString("\u0001")
    fun avoided(modelId: String, route: String) = preferences.getLong(avoidKey(modelId, route), 0) > System.currentTimeMillis()
    fun incidents(): List<String> = preferences.getString(INCIDENTS, null)?.split('\u0001').orEmpty()

    // Refait à chaque version de Groak : une mise à jour du moteur peut corriger ou changer la précision.
    private fun precisionKey(modelId: String) = "precision:${fr.minot.BuildConfig.VERSION_CODE}:$modelId"
    /** Résultat du test de recopie sur GPU, ou null s’il n’a pas encore eu lieu. */
    fun precision(modelId: String): Precision? = preferences.getString(precisionKey(modelId), null)?.let { name -> Precision.entries.firstOrNull { it.name == name } }
    fun precision(modelId: String, value: Precision) = preferences.edit { putString(precisionKey(modelId), value.name) }

    /** Marque posée pendant une réponse. Si Android arrête Groak faute de mémoire, [recover] réduit la fenêtre. */
    fun answering(modelId: String?, window: Int = 0) = preferences.edit(commit = true) {
        if (modelId == null || window <= SMALL_WINDOW) remove(ANSWERING) else putString(ANSWERING, "$window:$modelId")
    }
    /** [starved] : le dernier arrêt vient d’un manque de mémoire ou d’un plantage natif. Renvoie vrai si la fenêtre a été réduite. */
    fun recover(starved: Boolean): Boolean {
        val mark = preferences.getString(ANSWERING, null) ?: return false
        val size = mark.substringBefore(':').toIntOrNull() ?: 0
        preferences.edit(commit = true) {
            remove(ANSWERING)
            if (starved && size > SMALL_WINDOW) putInt("window:" + mark.substringAfter(':'), (size / 2).coerceAtLeast(SMALL_WINDOW))
        }
        return starved && size > SMALL_WINDOW
    }

    var preferred: Accelerator?
        get() = preferences.getString(PREFERRED, null)?.let { name -> Accelerator.entries.firstOrNull { it.name == name } }
        set(value) = preferences.edit { if (value == null) remove(PREFERRED) else putString(PREFERRED, value.name) }

    fun fastest(modelId: String): Accelerator? =
        preferences.getString("fastest:$modelId", null)?.let { name -> Accelerator.entries.firstOrNull { it.name == name } }

    fun rememberFastest(modelId: String, accelerator: Accelerator) =
        preferences.edit { putString("fastest:$modelId", accelerator.name); putString("swift:$modelId", accelerator.name) }
    /** Le plus rapide pour un modèle long. Les mesures d’avant la version 0.16 ne comptent pas : son moteur GPU n’était pas le même. */
    fun swift(modelId: String): Accelerator? = preferences.getString("swift:$modelId", null)?.let { name -> Accelerator.entries.firstOrNull { it.name == name } }

    /** Nombre de cœurs le plus rapide, mesuré sur ce téléphone, ou 0. [engine] : « lite » ou « long ». */
    fun threads(engine: String): Int = preferences.getInt("threads:$engine", 0)
    fun threads(engine: String, count: Int) = preferences.edit { putInt("threads:$engine", count) }

    /** Écriture anticipée utile à ce modèle sur ce moteur, d’après une mesure, ou null si rien n’a été mesuré. */
    fun drafts(modelId: String, accelerator: Accelerator): Boolean? = "drafts:$modelId:$accelerator".let { if (preferences.contains(it)) preferences.getBoolean(it, true) else null }
    fun drafts(modelId: String, accelerator: Accelerator, on: Boolean) = preferences.edit { putBoolean("drafts:$modelId:$accelerator", on) }
    /** Petit modèle d’anticipation mis de côté après un plantage, jusqu’à la prochaine version. */
    fun scoutless(modelId: String) = preferences.getInt("scoutless:$modelId", 0) == fr.minot.BuildConfig.VERSION_CODE
    fun dropScout(modelId: String) = preferences.edit { putInt("scoutless:$modelId", fr.minot.BuildConfig.VERSION_CODE) }

    fun blocked(modelId: String): Set<Accelerator> =
        Accelerator.entries.filterTo(mutableSetOf()) { "$modelId:${it.name}" in blockedKeys() }

    fun block(modelId: String, accelerator: Accelerator) =
        preferences.edit { putStringSet(BLOCKED, blockedKeys() + "$modelId:${accelerator.name}") }

    fun unblockAll() = preferences.edit { remove(BLOCKED); preferences.all.keys.filter { it.startsWith("avoid:") }.forEach(::remove) }

    fun <T> guarded(modelId: String, accelerator: Accelerator, window: Int = 0, full: Boolean = false, action: () -> T): T {
        if (accelerator == Accelerator.CPU && window <= SMALL_WINDOW) return action()
        preferences.edit(commit = true) { putString(PENDING, "$modelId:${accelerator.name}"); putInt(PENDING_WINDOW, window); putBoolean(PENDING_FULL, full) }
        try {
            return action()
        } finally {
            preferences.edit(commit = true) { remove(PENDING); remove(PENDING_WINDOW); remove(PENDING_FULL) }
        }
    }

    private fun blockedKeys(): Set<String> = preferences.getStringSet(BLOCKED, null).orEmpty()

    private companion object {
        const val PENDING = "pending"
        const val INCIDENTS = "incidents"
        const val PENDING_WINDOW = "pending_window"
        const val PENDING_FULL = "pending_full"
        const val ANSWERING = "answering"
        const val BLOCKED = "blocked"
        const val PREFERRED = "preferred"
    }
}
