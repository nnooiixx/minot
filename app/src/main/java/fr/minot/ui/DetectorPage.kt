package fr.minot.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.MinotApplication
import fr.minot.ai.*
import fr.minot.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.Locale

data class DetectorState(
    val phone: Phone? = null,
    /** Étape de l’analyse en cours, ou null. */
    val scanning: String? = null,
    val ranked: Map<Need, List<Advice>> = emptyMap(),
    val compared: Int = 0,
    val note: String? = null,
    /** Modèle à l’essai, avancement et étape. */
    val trying: String? = null, val progress: Float = 0f, val step: String = "",
    /** Nombre de voix françaises hors ligne, et qualité de la meilleure ; null tant qu’Android n’a pas répondu. */
    val voices: Int? = null, val clear: Boolean = false,
)

class DetectorViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val saved = app.getSharedPreferences("minot_detector", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(DetectorState())
    val state = mutable.asStateFlow()
    private var job: Job? = null

    init {
        // Déjà analysé une fois : le classement s’affiche tout de suite et suit la liste, les téléchargements et les essais.
        viewModelScope.launch { combine(app.modelManager.modelsState, app.downloads.state.map { all -> all.values.count { it.done } }.distinctUntilChanged()) { _, _ -> }.collect { if (saved.getBoolean("scanned", false) && mutable.value.scanning == null) rank() } }
    }
    fun open() { viewModelScope.launch {
        val phone = withContext(Dispatchers.IO) { Phone.of(app) }
        mutable.update { it.copy(phone = phone) }
        if (saved.getBoolean("scanned", false) && job?.isActive != true) rank()
        listenForVoices()
    } }

    private suspend fun rank() = withContext(Dispatchers.Default) {
        val phone = Phone.of(app); val models = app.modelManager.models; val trials = app.trials.all()
        val ranked = Need.entries.associateWith { 
            // Trois conseils, plus celui que tu utilises déjà s’il est moins bien classé.
            val all = Detector.rank(models, phone, trials, it, app.modelManager::isDownloaded); all.take(3) + all.drop(3).filter { a -> app.modelManager.isDownloaded(a.model) }.sortedByDescending { a -> a.trial != null }.take(1) }.filterValues { it.isNotEmpty() }
        mutable.update { it.copy(phone = phone, ranked = ranked, compared = models.count { m -> m.role == ModelRole.CONVERSATION || m.role == ModelRole.TRANSCRIPTION }) }
    }
    private suspend fun listenForVoices() {
        val voice = fr.minot.voice.Speaker(app)
        try { val all = if (voice.open()) voice.voices() else emptyList(); mutable.update { it.copy(voices = all.size, clear = all.any { v -> "Haute" in v.label }) } }
        catch (stop: CancellationException) { throw stop } catch (_: Exception) {} finally { voice.close() }
    }

    fun scan() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            mutable.update { it.copy(scanning = "Je regarde ta puce et ta mémoire", note = null, ranked = emptyMap()) }
            try {
                pause(500)
                mutable.update { it.copy(scanning = "Je cherche les derniers modèles publiés") }
                val fresh = withTimeoutOrNull(45_000) { app.modelManager.refreshCatalog(true) }
                mutable.update { it.copy(scanning = "Je compare leur qualité et leur vitesse ici") }
                pause(500)
                rank()
                saved.edit { putBoolean("scanned", true) }
                if (fresh == null || fresh.error != null) mutable.update { it.copy(note = "Liste en ligne incomplète. Le classement utilise les dernières fiches connues.") }
            } finally { mutable.update { it.copy(scanning = null) } }
        }
    }
    private suspend fun pause(ms: Long) { if (app.settings.options.value.motion) delay(ms) }

    fun tryOut(model: AiModel) {
        if (job?.isActive == true) return
        if (!app.care.pace.allowed || app.care.vitals.value.heat >= 3) { mutable.update { it.copy(note = "Laisse d’abord refroidir le téléphone : la mesure serait fausse.") }; return }
        job = viewModelScope.launch {
            mutable.update { it.copy(trying = model.id, progress = 0f, step = "Préparation", note = null) }
            try {
                val trial = app.examiner.run(model) { part, step -> mutable.update { it.copy(progress = part, step = step) } }
                app.trials[model.id] = trial
                if (trial.failed) mutable.update { it.copy(note = model.name + " ne marche pas bien sur ce téléphone. Il ne sera plus conseillé.") }
                rank()
            } catch (stop: CancellationException) { throw stop }
            catch (error: Exception) { mutable.update { it.copy(note = error.message ?: "L’essai a échoué.") } }
            finally { mutable.update { it.copy(trying = null) } }
        }
    }
    fun stop() { job?.cancel() }
}

private fun decimal(value: Double, digits: Int = 0) = String.format(Locale.FRANCE, "%.${digits}f", value)
/** Une vitesse parlante : des mots pour l’écriture, des secondes pour l’écoute. */
internal fun Advice.speed(): String = (if (need == Need.LISTEN) "≈ " + decimal(pace, if (pace < 10) 1 else 0) + " s pour 10 s de voix" else "≈ " + decimal((pace * .7).coerceAtLeast(1.0)) + " mots/s") + if (measured) " · mesuré" else " · estimé"

@Composable
fun DetectorPage(items: List<ModelUiState>, busy: Boolean, fetch: (AiModel) -> Unit, pause: (AiModel) -> Unit, use: (ModelUiState) -> Unit, back: () -> Unit) {
    val app = LocalContext.current.applicationContext as MinotApplication
    val vm: DetectorViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val options by app.settings.options.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.open() }
    DisposableEffect(Unit) { onDispose { vm.stop() } }
    val known = items.associateBy { it.model.id }
    Column {
        Bar("Détecteur", back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(state.scanning ?: if (state.ranked.isEmpty()) "Quel modèle est fait pour ton téléphone ?" else "Voici les meilleurs pour ce téléphone.", style = fonts.titleLarge)
                    Text(if (state.scanning != null) "Quelques secondes…" else if (state.ranked.isEmpty()) "Je compare tous les modèles compatibles publiés sur Hugging Face avec ta puce et ta mémoire."
                        else "${state.compared} modèles comparés" + since(app.modelManager.refreshedAt), Modifier.padding(top = 5.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                }
                Mascot(Modifier.size(92.dp), when { state.trying != null -> Mood.THINKING; state.scanning != null -> Mood.SEARCHING; state.ranked.isNotEmpty() -> Mood.HAPPY; else -> Mood.HELLO })
            }
            state.phone?.let { phone -> Panel { Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Trait("Puce", phone.soc ?: "${phone.cores} cœurs")
                if (phone.megahertz > 0) Trait("Processeur", "${phone.cores} cœurs, ${decimal(phone.megahertz / 1000.0, 1)} GHz")
                Trait("Mémoire", decimal(phone.ram / 1e9) + " Go")
                if (phone.free > 0) Trait("Place libre", formatBytes(phone.free))
            } } }
            state.note?.let { Text(it, style = fonts.bodyMedium, color = colors.error) }
            when {
                state.scanning != null -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { Loader(26.dp) }
                state.ranked.isEmpty() -> Primary("Trouver les meilleurs modèles", Glyph.SEARCH) { vm.scan() }
                else -> {
                    val picks = listOfNotNull(state.ranked[Need.CHAT]?.first(), state.ranked[Need.VISION]?.first()?.takeIf { state.ranked[Need.CHAT]?.first()?.model?.vision != true }, state.ranked[Need.LISTEN]?.first())
                        .map { it.model }.filter { m -> known[m.id].let { it == null || !it.downloaded && !it.downloading } && !m.gated }.distinctBy { it.id }
                    val size = picks.sumOf { it.sizeBytes }
                    if (picks.size > 1 && (state.phone?.free ?: 0L).let { it == 0L || size + 700_000_000L < it }) Primary("Installer les ${picks.size} meilleurs · " + formatBytes(size), Glyph.DOWNLOAD) { picks.forEach(fetch) }
                    state.ranked.forEach { (need, list) ->
                        Heading(need.title)
                        val first = state.ranked[Need.CHAT]?.first()?.model
                        if (need == Need.VISION && list.first().model.id == first?.id) Panel { Text("${first.name} lit aussi tes photos : un seul modèle suffit.", Modifier.padding(vertical = 10.dp), style = fonts.bodyMedium) }
                        else list.forEachIndexed { i, advice -> known[advice.model.id]?.let { item -> AdviceCard(advice, item, i == 0, state, busy, { fetch(item.model) }, { pause(item.model) }, { use(item) }, { vm.tryOut(item.model) }, vm::stop) } }
                    }
                }
            }
            if (state.ranked.isNotEmpty()) {
                Heading("Te répondre à voix haute")
                Voices(state)
                Secondary("Relancer l’analyse", Glyph.REFRESH, Modifier.fillMaxWidth(), state.trying == null) { vm.scan() }
                Text("« Estimé » vient de la taille du modèle et de ta puce. « Essai réel » mesure la vitesse, pose huit questions en français, montre une image et lance l’écoute, puis le classement se corrige.", style = fonts.bodySmall, color = colors.onSurfaceVariant)
            }
            Panel { Toggle("Surveiller les nouveautés", "Chaque jour en Wi-Fi, je relis la liste publique des modèles et je te préviens si l’un est meilleur pour ce téléphone. Rien sur toi ni sur ton téléphone n’est envoyé.", options.watch) { on ->
                app.settings.update { it.copy(watch = on) }; CatalogWatch.plan(app, on) } }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun since(at: Long): String { val hours = (System.currentTimeMillis() - at) / 3_600_000; return when { at <= 0 -> ""; hours < 1 -> " · liste à jour"; hours < 48 -> " · liste d’il y a $hours h"; else -> " · liste d’il y a ${hours / 24} jours" } }

@Composable
private fun Trait(key: String, value: String) = Row(Modifier.fillMaxWidth()) { Text(key, Modifier.weight(1f), style = fonts.bodyMedium, color = colors.onSurfaceVariant); Text(value, style = fonts.titleSmall) }

@Composable
private fun AdviceCard(advice: Advice, item: ModelUiState, best: Boolean, state: DetectorState, busy: Boolean, fetch: () -> Unit, pause: () -> Unit, use: () -> Unit, tryOut: () -> Unit, stop: () -> Unit) {
    val m = advice.model; val trying = state.trying == m.id; val idle = state.trying == null && !busy
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (best) colors.surfaceContainer else colors.surface)
        .border(1.dp, if (best) Leaf else colors.outlineVariant, MaterialTheme.shapes.medium).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pixel(m.picture(), Modifier.size(if (best) 42.dp else 30.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(m.name, style = if (best) fonts.titleLarge else fonts.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(formatBytes(m.sizeBytes) + " · " + advice.speed(), style = fonts.bodySmall, color = colors.onSurfaceVariant)
            }
            when {
                item.downloading -> Action(Glyph.PAUSE, "Suspendre " + m.name, perform = pause)
                item.downloaded -> if (best) Caption(if (item.selected) "Actif" else "Installé", colors.primary) else Mark(Glyph.CHECK, colors.primary, 18.dp)
                !best -> Action(Glyph.DOWNLOAD, "Télécharger " + m.name, perform = fetch)
            }
        }
        if (best || advice.trial?.asked?.let { it > 0 } == true) Text(advice.reason + if (m.gated) " Licence à accepter sur huggingface.co." else "", style = fonts.bodyMedium)
        if (item.downloading) { Meter(item.progress); Text(if (item.waiting) "En attente du réseau" else "${item.progress} %", style = fonts.bodySmall, color = colors.onSurfaceVariant) }
        else if (trying) { Meter((state.progress * 100).toInt()); Row(verticalAlignment = Alignment.CenterVertically) {
            Text(state.step + "…", Modifier.weight(1f), style = fonts.bodySmall, color = colors.onSurfaceVariant); TextButton(onClick = stop, shape = MaterialTheme.shapes.small) { Text("Arrêter") } } }
        else if (item.downloaded) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(if (advice.trial == null) "Essai réel" else "Refaire", Glyph.GAUGE, Modifier.weight(1f), idle, tryOut)
            if (!item.selected) Secondary("Utiliser", Glyph.CHECK, Modifier.weight(1f), idle, use)
        }
        else if (best) Secondary("Télécharger", Glyph.DOWNLOAD, Modifier.fillMaxWidth(), true, fetch)
    }
}

@Composable
private fun Voices(state: DetectorState) {
    val context = LocalContext.current
    Panel { OptionRow(Glyph.SOUND, when { state.voices == null -> "Voix du téléphone"; state.voices == 0 -> "Aucune voix française hors ligne"; state.clear -> "Voix de haute qualité installée"; else -> "Voix simple installée" },
        when { state.voices == null -> "Recherche des voix installées…"; state.voices == 0 || !state.clear -> "Ouvre les réglages d’Android pour installer une voix française de haute qualité."; else -> "${state.voices} voix françaises marchent sans réseau. Choisis la tienne dans Réglages." }) {
        runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    } }
}
