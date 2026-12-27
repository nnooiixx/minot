package fr.minot.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.BuildConfig
import fr.minot.MinotApplication
import fr.minot.WebMode
import fr.minot.assistant.*
import fr.minot.memory.Secrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsRoutes(val memory: () -> Unit, val bench: () -> Unit, val storage: () -> Unit, val update: () -> Unit, val unload: (() -> Unit)?, val back: () -> Unit)

@Composable
fun SettingsPage(app: MinotApplication, call: CallViewModel, list: List<ModelUiState>, go: SettingsRoutes) {
    val options by app.settings.options.collectAsStateWithLifecycle()
    val voices by call.voices.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf<Pair<String, String>?>(null) }
    var explaining by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { call.loadVoices() }
    DisposableEffect(Unit) { onDispose { call.closeVoices() } }
    Column {
        Bar("Réglages", go.back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(114.dp).clip(RoundedCornerShape(22.dp))) {
                Calanques(Modifier.fillMaxWidth().align(Alignment.BottomCenter).wrapContentHeight(unbounded = true, align = Alignment.Bottom))
                Mascot(Modifier.size(70.dp).align(Alignment.Center), Mood.HAPPY)
            }
            Caption("Apparence")
            Choices(listOf("Auto", "Clair", "Sombre", "Noir"), options.theme) { mode -> app.settings.update { it.copy(theme = mode) } }
            if (options.theme == 3) Text("Noir absolu : sur un écran AMOLED, les pixels noirs sont éteints.", style = fonts.bodySmall, color = colors.onSurfaceVariant)
            Toggle("Animations", "Jusqu’à la fréquence maximale de l’écran", options.motion) { on -> app.settings.update { it.copy(motion = on) } }
            Toggle("Vibrations", null, options.haptics) { on -> app.settings.update { it.copy(haptics = on) } }
            HorizontalDivider(color = colors.outlineVariant)
            Caption("Voix")
            OptionRow(Glyph.CALL, "Voix de Minot", voices?.let { all -> all.firstOrNull { it.id == options.voice }?.label ?: if (all.isEmpty()) "Aucune voix française hors ligne" else "Automatique" } ?: "Chargement…") { choosing = true }
            Text("Vitesse", style = fonts.titleMedium)
            Slider(options.rate, { value -> app.settings.update { it.copy(rate = value) } }, valueRange = .7f..1.5f, steps = 7, onValueChangeFinished = { call.preview(options.voice, options.rate) })
            Toggle("Interrompre en parlant", "À désactiver si Minot s’interrompt lui-même", options.bargeIn) { on -> app.settings.update { it.copy(bargeIn = on) } }
            var chosen by remember { mutableStateOf(isAssistant(context)) }
            androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { chosen = isAssistant(context); onPauseOrDispose {} }
            OptionRow(Glyph.MIC, "Assistant du téléphone", if (chosen) "Minot s’ouvre avec le bouton latéral" else "Ouvrir Minot avec le bouton latéral") { if (!chosen) explaining = true else openAssistantSettings(context) }
            HorizontalDivider(color = colors.outlineVariant)
            Caption("Recherche Web")
            Choices(WebMode.entries.map { it.label }, options.web.ordinal) { index -> app.settings.update { it.copy(web = WebMode.entries[index]) } }
            Text(when (options.web) {
                WebMode.NEVER -> "Minot ne cherche que si tu actives le bouton Web."
                WebMode.ASK -> "Si une question demande des informations récentes, Minot te propose de chercher."
                WebMode.AUTO -> "Minot cherche sans demander quand une question semble récente. Jamais dans une discussion privée."
            }, style = fonts.bodySmall, color = colors.onSurfaceVariant)
            OptionRow(Glyph.LOCK, "Clé Brave Search", "Facultatif : un moteur de plus, plus fiable") { key = Secrets.BRAVE to "Clé Brave Search" }
            HorizontalDivider(color = colors.outlineVariant)
            Caption("Sur cet appareil")
            OptionRow(Glyph.BRAIN, "Mémoire", "Préférences et discussions chiffrées", go.memory)
            OptionRow(Glyph.GAUGE, "Performances", "GPU, NPU et test de vitesse", go.bench)
            OptionRow(Glyph.DEVICE, "Stockage des modèles", formatBytes(list.sumOf { it.downloadedBytes }), go.storage)
            OptionRow(Glyph.LOCK, "Jeton Hugging Face", "Pour les modèles sous licence, comme Gemma 3") { key = Secrets.HUGGING_FACE to "Jeton Hugging Face" }
            go.unload?.let { OptionRow(Glyph.PAUSE, "Libérer la mémoire", "Décharger le modèle actif", it) }
            OptionRow(Glyph.REFRESH, "Vérifier les mises à jour", "Minot " + BuildConfig.VERSION_NAME, go.update)
            Toggle("Proposer aussi les bêtas", "Versions de test, installées à côté de celle-ci", options.betas) { on -> app.settings.update { it.copy(betas = on) } }
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Pixel(Sprite.TREE, Modifier.size(36.dp))
                Text("Chat, dictée, voix, photos et documents sont traités sur ton téléphone. Une recherche envoie seulement ses mots à Brave (si tu as une clé), DuckDuckGo ou Wikipédia, puis Minot ouvre les pages trouvées. " +
                    "Ces sites voient ton adresse IP. Le catalogue (Hugging Face) et les mises à jour (GitHub) utilisent aussi Internet.",
                    Modifier.padding(start = 14.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    key?.let { (name, label) -> SecretDialog(app, name, label) { key = null } }
    if (explaining) AlertDialog(onDismissRequest = { explaining = false }, containerColor = colors.surface, title = { Text("Minot à la place de Gemini", style = fonts.headlineSmall) }, text = {
        Text("1. Touche « Application d’assistance numérique », puis choisis Minot.\n2. Sur un Samsung, vérifie aussi Réglages → Fonctions avancées → Bouton latéral → Appui long → Assistant numérique.\n\n" +
            "Un appui long ouvre alors la conversation vocale. Minot ne lit pas ton écran. Il devient aussi le service de dictée d’Android, en local. Tu peux revenir en arrière au même endroit.", style = fonts.bodyMedium)
    }, confirmButton = { TextButton(onClick = { explaining = false; openAssistantSettings(context) }) { Text("Ouvrir les réglages") } }, dismissButton = { TextButton(onClick = { explaining = false }) { Text("Plus tard") } })
    if (choosing) AlertDialog(onDismissRequest = { choosing = false }, containerColor = colors.surface, title = { Text("Voix de Minot", style = fonts.headlineSmall) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                (listOf(fr.minot.voice.VoiceChoice("", "Automatique")) + voices.orEmpty()).forEach { voice ->
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable {
                        val id = voice.id.ifEmpty { null }
                        app.settings.update { it.copy(voice = id) }
                        call.preview(id, options.rate)
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton((options.voice ?: "") == voice.id, null, Modifier.padding(end = 12.dp))
                        Text(voice.label, style = fonts.bodyLarge)
                    }
                }
                TextButton(onClick = { runCatching { context.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS")) } }) { Text("Ajouter des voix dans Android") }
            }
        }, confirmButton = { TextButton(onClick = { choosing = false }) { Text("Fermer") } })
}

@Composable
private fun SecretDialog(app: MinotApplication, name: String, label: String, close: () -> Unit) {
    var value by remember { mutableStateOf("") }
    var present by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(name) { present = withContext(Dispatchers.IO) { app.secrets.get(name) != null } }
    fun save(text: String) = scope.launch {
        problem = withContext(Dispatchers.IO) { runCatching { app.secrets.set(name, text) }.exceptionOrNull()?.let { it.message ?: "Enregistrement impossible" } }
        if (problem == null) close()
    }
    AlertDialog(onDismissRequest = close, containerColor = colors.surface, title = { Text(label, style = fonts.headlineSmall) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (name == Secrets.BRAVE) "Crée une clé sur brave.com/search/api. Elle est chiffrée sur ce téléphone et envoyée uniquement à api.search.brave.com."
                else "Accepte la licence du modèle sur huggingface.co, puis crée un jeton en lecture seule. Il est chiffré et envoyé uniquement à huggingface.co.", style = fonts.bodyMedium)
            OutlinedTextField(value, { value = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), placeholder = { Text(if (present) "Déjà enregistré" else "Coller ici") })
            problem?.let { Text(it, color = colors.error, style = fonts.bodySmall) }
        }
    }, confirmButton = { TextButton(onClick = { save(value) }, enabled = value.isNotBlank()) { Text("Enregistrer") } },
        dismissButton = { Row { if (present) TextButton(onClick = { save("") }) { Text("Supprimer", color = colors.error) }; TextButton(onClick = close) { Text("Annuler") } } })
}
