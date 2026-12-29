package fr.minot.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import fr.minot.Finder
import fr.minot.WebMode
import fr.minot.assistant.*
import fr.minot.memory.Secrets
import fr.minot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsRoutes(val memory: () -> Unit, val bench: () -> Unit, val storage: () -> Unit, val update: () -> Unit, val unload: (() -> Unit)?, val back: () -> Unit, val intro: () -> Unit = {}, val connect: () -> Unit = {})

enum class Section(val title: String, val detail: String, val glyph: Glyph) {
    LOOK("Apparence", "Thème, animations, vibrations", Glyph.EYE),
    VOICE("Voix", "Voix, vitesse, bouton latéral", Glyph.CALL),
    WEB("Web", "Quand chercher, et avec quoi", Glyph.GLOBE),
    ENGINE("Moteur", "Vitesse, stockage, licences", Glyph.BOLT),
    ABOUT("À propos", "Mises à jour, confidentialité", Glyph.HEART),
}

@Composable
fun SettingsPage(app: MinotApplication, call: CallViewModel, list: List<ModelUiState>, section: Section?, open: (Section?) -> Unit, go: SettingsRoutes) {
    val options by app.settings.options.collectAsStateWithLifecycle()
    val voices by call.voices.collectAsStateWithLifecycle()
    var key by remember { mutableStateOf<Pair<String, String>?>(null) }
    var explaining by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { call.loadVoices() }
    DisposableEffect(Unit) { onDispose { call.closeVoices() } }
    Column {
        Bar(section?.title ?: "Réglages", { if (section == null) go.back() else open(null) })
        androidx.compose.animation.AnimatedContent(section, transitionSpec = {
            val way = if (targetState == null) -1 else 1
            if (!options.motion) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
            else (slideInHorizontally(spring(.9f, 380f)) { it * way / 3 } + fadeIn()) togetherWith (slideOutHorizontally(spring(.95f, 380f)) { -it * way / 6 } + fadeOut())
        }, label = "rubrique") { shown ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (shown) {
                    null -> {
                        Panel {
                            OptionRow(Glyph.PLUG, "Connecteurs", "Agir sur le téléphone, vols, serveurs MCP", go.connect)
                            Section.entries.forEach { s -> Rule(); OptionRow(s.glyph, s.title, s.detail) { open(s) } }
                            Rule()
                            OptionRow(Glyph.LOCK, "Mémoire et données", "Souvenirs, rappels, sauvegarde", go.memory)
                        }
                        Caption("Groak " + BuildConfig.VERSION_NAME)
                    }
                    Section.LOOK -> {
                        Heading("Thème")
                        Choices(listOf("Auto", "Clair", "Sombre", "Noir"), options.theme) { mode -> app.settings.update { it.copy(theme = mode) } }
                        if (options.theme == 3) Text("Noir absolu : sur un écran AMOLED, les pixels noirs sont éteints.", style = fonts.bodySmall, color = colors.onSurfaceVariant)
                        Panel {
                            Toggle("Animations", "Jusqu’à la fréquence maximale de l’écran", options.motion) { on -> app.settings.update { it.copy(motion = on) } }
                            Rule()
                            Toggle("Vibrations", null, options.haptics) { on -> app.settings.update { it.copy(haptics = on) } }
                            Rule()
                            Toggle("Suivi en direct", "Une notification montre ce que fait Groak et prévient quand la réponse est prête", options.live) { on -> app.settings.update { it.copy(live = on) } }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { listOf(Mood.HELLO, Mood.THINKING, Mood.HAPPY).forEach { Mascot(Modifier.size(92.dp), it) } }
                    }
                    Section.VOICE -> {
                        var chosen by remember { mutableStateOf(isAssistant(context)) }
                        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { chosen = isAssistant(context); onPauseOrDispose {} }
                        Panel {
                            OptionRow(Glyph.CALL, "Voix de Groak", voices?.let { all -> all.firstOrNull { it.id == options.voice }?.label ?: if (all.isEmpty()) "Aucune voix française hors ligne" else "Automatique" } ?: "Chargement…") { choosing = true }
                            Rule()
                            Text("Vitesse", Modifier.padding(top = 12.dp), style = fonts.titleMedium)
                            Slider(options.rate, { value -> app.settings.update { it.copy(rate = value) } }, valueRange = .7f..1.5f, steps = 7, onValueChangeFinished = { call.preview(options.voice, options.rate) },
                                colors = SliderDefaults.colors(thumbColor = Leaf, activeTrackColor = Leaf, inactiveTrackColor = colors.outlineVariant, activeTickColor = OnLeaf, inactiveTickColor = colors.outline))
                            Rule()
                            Toggle("Interrompre en parlant", "À désactiver si Groak s’interrompt lui-même", options.bargeIn) { on -> app.settings.update { it.copy(bargeIn = on) } }
                        }
                        Panel { OptionRow(Glyph.MIC, "Assistant du téléphone", if (chosen) "Groak s’ouvre avec le bouton latéral" else "Ouvrir Groak avec le bouton latéral") { if (!chosen) explaining = true else openAssistantSettings(context) } }
                    }
                    Section.WEB -> {
                        Heading("Chercher sur le Web")
                        Choices(WebMode.entries.map { it.label }, options.web.ordinal) { index -> app.settings.update { it.copy(web = WebMode.entries[index]) } }
                        Text(when (options.web) {
                            WebMode.NEVER -> "Groak ne cherche que si tu actives le bouton Web."
                            WebMode.ASK -> "Quand Groak a besoin d’Internet pour répondre, il te demande d’abord."
                            WebMode.AUTO -> "Groak décide seul quand chercher. Jamais dans une discussion privée."
                        }, style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                        Heading("Méthode de recherche")
                        Choices(Finder.entries.map { it.label }, options.finder.ordinal) { index -> app.settings.update { it.copy(finder = Finder.entries[index]) } }
                        Text(when (options.finder) {
                            Finder.FAST -> "Environ une seconde. Les mots cherchés partent chez Exa, sinon Parallel, des moteurs faits pour les IA. Si aucun ne répond, le téléphone prend le relais."
                            Finder.PHONE -> "Ton téléphone ouvre lui-même DuckDuckGo ou Qwant et lit les pages, sans service entre les deux. Plus lent, et ces moteurs bloquent parfois la recherche automatique."
                        }, style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                        if (options.finder == Finder.FAST) Panel { OptionRow(Glyph.LOCK, "Clé Brave Search", "Facultatif : Brave passe alors en premier") { key = Secrets.BRAVE to "Clé Brave Search" } }
                    }
                    Section.ENGINE -> Panel {
                        OptionRow(Glyph.GAUGE, "Performances", "GPU, NPU et test de vitesse", go.bench)
                        Rule()
                        OptionRow(Glyph.DEVICE, "Stockage des modèles", formatBytes(list.sumOf { it.downloadedBytes }), go.storage)
                        Rule()
                        OptionRow(Glyph.LOCK, "Jeton Hugging Face", "Pour les modèles sous licence, comme Gemma 3") { key = Secrets.HUGGING_FACE to "Jeton Hugging Face" }
                        go.unload?.let { Rule(); OptionRow(Glyph.PAUSE, "Libérer la mémoire", "Décharger le modèle actif", it) }
                    }
                    Section.ABOUT -> {
                        Panel {
                            OptionRow(Glyph.REFRESH, "Vérifier les mises à jour", "Groak " + BuildConfig.VERSION_NAME, go.update)
                            Rule()
                            Toggle("Proposer aussi les bêtas", "Versions de test. Tes données et tes modèles restent en place", options.betas) { on -> app.settings.update { it.copy(betas = on) } }
                            Rule()
                            OptionRow(Glyph.TURN, "Revoir la présentation", null, go.intro)
                        }
                        Heading("Confidentialité")
                        Text("Chat, dictée, voix, photos et documents sont traités sur ton téléphone. Une recherche envoie seulement ses mots, choisis par Groak, à Exa ou Parallel (méthode rapide), Brave (si tu as une clé), DuckDuckGo, Qwant ou Wikipédia. Exa et Parallel peuvent conserver les recherches. Groak ouvre aussi certaines pages trouvées. La météo envoie seulement le nom de la ville à Open-Meteo, ou sa position à l’institut norvégien. " +
                            "Les services branchés dans Connecteurs reçoivent ce que tu acceptes de leur envoyer. Ces sites voient ton adresse IP. Le catalogue (Hugging Face) et les mises à jour (GitHub) utilisent aussi Internet.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                        Text("Ta ville est trouvée sur le téléphone, avec une position approximative qui n’est ni envoyée ni enregistrée. Son nom peut partir dans une recherche ; la météo reçoit les coordonnées de la ville, pas les tiennes. Ce que Groak apprend de toi reste ici, chiffré.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                        Caption("Police Geist, licence SIL OFL 1.1 · Villes GeoNames, CC BY 4.0")
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    key?.let { (name, label) -> SecretDialog(app, name, label) { key = null } }
    if (explaining) AlertDialog(onDismissRequest = { explaining = false }, containerColor = colors.surface, title = { Text("Groak à la place de Gemini", style = fonts.headlineSmall) }, text = {
        Text("1. Touche « Application d’assistance numérique », puis choisis Groak.\n2. Sur un Samsung, vérifie aussi Réglages → Fonctions avancées → Bouton latéral → Appui long → Assistant numérique.\n\n" +
            "Un appui long ouvre alors la conversation vocale. Groak ne lit pas ton écran. Il devient aussi le service de dictée d’Android, en local. Tu peux revenir en arrière au même endroit.", style = fonts.bodyMedium)
    }, confirmButton = { TextButton(onClick = { explaining = false; openAssistantSettings(context) }) { Text("Ouvrir les réglages") } }, dismissButton = { TextButton(onClick = { explaining = false }) { Text("Plus tard") } })
    if (choosing) AlertDialog(onDismissRequest = { choosing = false }, containerColor = colors.surface, title = { Text("Voix de Groak", style = fonts.headlineSmall) },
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
