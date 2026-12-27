package fr.minot.ui

import android.app.Application
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.MinotApplication
import fr.minot.ai.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.util.Locale

data class BenchState(val running: Accelerator? = null, val results: List<BenchResult> = emptyList(), val preferred: Accelerator? = null, val note: String? = null)

class BenchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val saved = app.getSharedPreferences("minot_bench", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(BenchState(preferred = app.accelerators.preferred))
    val state = mutable.asStateFlow()
    private var job: Job? = null

    fun show(model: AiModel) {
        if (job?.isActive == true) return
        val results = Accelerator.entries.mapNotNull { a ->
            saved.getString("${model.id}:${a.name}", null)?.let { raw -> runCatching {
                JSONObject(raw).run { BenchResult(a, getDouble("prefill"), getDouble("decode"), getDouble("first"), getDouble("load"), threads = optInt("threads"), plain = optDouble("plain", 0.0)) }
            }.getOrNull() }
        }
        mutable.update { it.copy(results = results, note = null) }
    }
    fun prefer(accelerator: Accelerator?) {
        app.accelerators.preferred = accelerator
        app.accelerators.unblockAll()
        mutable.update { it.copy(preferred = accelerator) }
        app.scope.launch { app.engine.release() }
    }
    fun run(model: AiModel) {
        if (job?.isActive == true) return
        val pace = app.care.pace
        if (!pace.allowed || app.care.vitals.value.heat >= 3) { mutable.update { it.copy(note = "Laisse d’abord refroidir le téléphone pour une mesure fiable.") }; return }
        job = viewModelScope.launch {
            mutable.update { it.copy(results = emptyList(), note = null) }
            try {
                for (accelerator in withContext(Dispatchers.IO) { app.engine.candidates(model) }) {
                    mutable.update { it.copy(running = accelerator) }
                    val result = app.engine.bench(model, accelerator)
                    if (result.error == null) saved.edit { putString("${model.id}:${accelerator.name}", JSONObject().put("prefill", result.prefill).put("decode", result.decode)
                        .put("first", result.firstToken).put("load", result.load).put("threads", result.threads).put("plain", result.plain).toString()) }
                    mutable.update { it.copy(results = it.results + result) }
                }
                fastest(mutable.value.results)?.let { best ->
                    app.accelerators.rememberFastest(model.id, best)
                    app.trials.speed(model.id, mutable.value.results.first { it.accelerator == best }.decode, best)
                }
            } finally { mutable.update { it.copy(running = null) } }
        }
    }
    fun stop() { job?.cancel() }
}

@Composable
fun BenchPage(model: AiModel?, busy: Boolean, back: () -> Unit) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as MinotApplication
    val vm: BenchViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val vitals by app.care.vitals.collectAsStateWithLifecycle()
    val options by app.settings.options.collectAsStateWithLifecycle()
    LaunchedEffect(model?.id) { model?.let(vm::show) }
    DisposableEffect(Unit) { onDispose { vm.stop() } }
    Column {
        Bar("Performances", back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Heading("Moteur de calcul")
            val choices = listOf(null, Accelerator.GPU, Accelerator.CPU)
            Choices(listOf("Auto", "GPU", "CPU"), choices.indexOf(state.preferred).coerceAtLeast(0)) { if (!busy && state.running == null) vm.prefer(choices[it]) }
            Text("Auto essaie le GPU puis revient au CPU en cas de problème. Un test de vitesse fait garder le plus rapide. Le NPU sert uniquement aux modèles marqués NPU, proposés si ta puce est compatible.",
                style = fonts.bodySmall, color = colors.onSurfaceVariant)
            Panel { Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Fact("Puce", deviceSoc() ?: "Non communiquée")
            Fact("Température", vitals.warmth)
            Fact("Batterie", "${vitals.battery} %" + (if (vitals.charging) " · en charge" else "") + if (vitals.saver) " · économie d’énergie" else "")
            } }
            Panel { Toggle("Préparer le modèle à l’avance", "Au lancement, sauf si la batterie est faible ou le téléphone chaud", options.preload) { on -> app.settings.update { it.copy(preload = on) } } }
            Heading("Test sur ce téléphone")
            Text(model?.let { "Mesure la vitesse de ${it.name} avec chaque moteur, cherche le bon nombre de cœurs et garde l’écriture anticipée si elle aide. Compte deux à cinq minutes." } ?: "Télécharge un modèle de conversation pour lancer le test.", style = fonts.bodyMedium)
            state.results.forEach { result -> ResultCard(result, state.results.count { it.error == null } > 1 && fastest(state.results) == result.accelerator) }
            state.running?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Mascot(Modifier.size(74.dp), Mood.THINKING); Text("Mesure du ${it.label}…", style = fonts.titleMedium)
                }
            }
            state.note?.let { Text(it, style = fonts.bodyMedium, color = colors.error) }
            if (state.running == null) Primary("Lancer le test", Glyph.GAUGE, model != null && !busy) { model?.let(vm::run) }
            else Primary("Arrêter après cette mesure", Glyph.STOP) { vm.stop() }
            val context = androidx.compose.ui.platform.LocalContext.current
            Panel { OptionRow(Glyph.SHARE, "Partager un rapport technique", "Vitesse, puce, température et voix. Aucune discussion.") { shareText(context, report(app, model, state.results)) } }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Uniquement des mesures : ni message, ni souvenir, ni nom de fichier. */
internal fun report(app: MinotApplication, model: AiModel?, results: List<BenchResult>): String = buildString {
    val vitals = app.care.vitals.value
    val memory = android.app.ActivityManager.MemoryInfo().also { app.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }
    appendLine("Rapport Groak ${fr.minot.BuildConfig.VERSION_NAME}")
    appendLine("Téléphone : ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}, puce ${deviceSoc() ?: "inconnue"}, ${memory.totalMem / 1_000_000_000} Go de mémoire")
    appendLine("État : température ${vitals.warmth}, statut Android ${vitals.thermal}/6, batterie ${vitals.battery} %${if (vitals.charging) " en charge" else ""}")
    appendLine("Modèle : ${model?.name ?: "aucun"}, moteur ${app.engine.status.value.let { s -> s.accelerator?.label?.plus(" ${s.window}" + if (s.opened in 1 until s.window) " (ouvert à ${s.opened})" else "") ?: "non chargé" }}")
    model?.let { m -> val s = app.engine.status.value; appendLine("Contexte : ${app.engine.contextTokens(m)} jetons sur ${app.engine.maxTokens(m)}, réglage ${app.settings.options.value.window}, limite ${app.accelerators.cap(m.id)}, dernière réponse ${s.used}, chiffres GPU ${app.engine.precision(m) ?: "non testés"}") }
    model?.let { m -> app.accelerators.blocked(m.id).takeIf { it.isNotEmpty() }?.let { appendLine("Moteurs écartés : " + it.joinToString { a -> a.label }) } }
    appendLine("Mémoire libre : ${memory.availMem / 1_000_000} Mo")
    app.accelerators.incidents().forEach { appendLine("Incident du moteur long, $it") }
    results.forEach { r -> appendLine("${r.accelerator.label} : " + (r.error ?: String.format(Locale.FRANCE, "lecture %.0f tok/s, génération %.1f tok/s, première réponse %.2f s, chargement %.2f s, cœurs %d, sans anticipation %.1f tok/s", r.prefill, r.decode, r.firstToken, r.load, r.threads, r.plain))) }
    append("Dernière conversation vocale : ${app.calls}")
}

@Composable
private fun Fact(key: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(key, Modifier.weight(1f), style = fonts.bodyMedium, color = colors.onSurfaceVariant); Text(value, style = fonts.titleSmall)
}

@Composable
private fun ResultCard(result: BenchResult, best: Boolean) {
    fun number(value: Double, digits: Int = 1) = String.format(Locale.FRANCE, "%.${digits}f", value)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer)
        .border(1.dp, if (best) colors.secondary else colors.outlineVariant, MaterialTheme.shapes.medium).padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(result.accelerator.label, Modifier.weight(1f), style = fonts.titleLarge)
            if (best) Caption("Le plus rapide", colors.secondary)
        }
        if (result.error != null) Text(result.error, style = fonts.bodyMedium, color = colors.onSurfaceVariant)
        else {
            Speed("Lecture", result.prefill, 1500.0); Speed("Génération", result.decode, 40.0)
            Fact("Première réponse", number(result.firstToken, 2) + " s")
            Fact("Chargement", number(result.load, 2) + " s")
            if (result.threads > 0) Fact("Cœurs retenus", "${result.threads}")
            if (result.plain > 0) Fact("Écriture anticipée", if (result.decode > result.plain * 1.02) "+" + number((result.decode / result.plain - 1) * 100, 0) + " %" else "Coupée, sans gain ici")
        }
    }
}

/** Barre de vitesse, à l’échelle d’un très bon téléphone. */
@Composable
private fun Speed(name: String, value: Double, top: Double) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Fact(name, String.format(Locale.FRANCE, if (value < 100) "%.1f tok/s" else "%.0f tok/s", value)); Meter((value / top * 100).toInt().coerceIn(2, 100))
}
