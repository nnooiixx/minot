package fr.minot.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.MinotApplication
import fr.minot.tools.*
import fr.minot.ui.theme.*
import kotlinx.coroutines.launch

/** Nom lisible, dessin et exemple d’un outil du téléphone. */
private class Face(val tools: Set<String>, val glyph: Glyph, val name: String, val example: String, val need: String? = null)
private val faces = listOf(
    Face(setOf("agenda", "rendez_vous"), Glyph.CLOCK, "Agenda", "J’ai quoi demain ?", android.Manifest.permission.READ_CALENDAR),
    Face(setOf("contact", "appeler", "message"), Glyph.CALL, "Contacts, appels et messages", "Appelle Marie", android.Manifest.permission.READ_CONTACTS),
    Face(setOf("notifications"), Glyph.EYE, "Notifications", "Résume mes notifications", NOTICES),
    Face(setOf("position", "lieux_autour"), Glyph.PLACE, "Position et lieux proches", "Une pharmacie près de moi", fr.minot.place.Whereabouts.NEED),
    Face(setOf("presse_papiers"), Glyph.COPY, "Texte copié", "Résume ce que je viens de copier"),
    Face(setOf("lampe", "volume", "sonnerie", "reglages", "etat"), Glyph.DEVICE, "Lampe, son, batterie, réglages", "Allume la lampe"),
    Face(setOf("musique", "musique_en_cours"), Glyph.SOUND, "Musique", "Mets de la musique de Jul"),
    Face(setOf("ouvrir_application", "itineraire"), Glyph.ARROW, "Applications et trajets", "Emmène-moi à la gare"),
    Face(setOf("liste"), Glyph.CHECK, "Listes", "Ajoute du lait à ma liste de courses"),
    Face(setOf("minuteur", "reveil", "rappel"), Glyph.BELL, "Rappels, réveils, minuteurs", "Réveille-moi une heure avant mon train de 8 h"),
)
internal fun faceOf(tool: String): Glyph = faces.firstOrNull { tool in it.tools }?.glyph ?: Glyph.BOLT

/** Ouvre la page d’Android où l’on autorise la lecture des notifications. */
internal fun openNoticeAccess(context: Context) {
    val direct = if (android.os.Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, Inbox::class.java).flattenToString()) else null
    if (direct == null || runCatching { context.startActivity(direct) }.isFailure) runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

/** [strong] : le modèle choisi sait utiliser un serveur. [ask] prépare une demande dans la discussion. */
@Composable
internal fun ConnectorsPage(app: MinotApplication, strong: Boolean, ask: (String) -> Unit, back: () -> Unit) {
    val options by app.settings.options.collectAsStateWithLifecycle()
    val mine by app.connectors.list.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<Pair<String, String>?>(null) }
    // Relu au retour des réglages d’Android.
    var turn by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { turn++; onPauseOrDispose {} }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { turn++ }
    fun allow(need: String) { if (need == NOTICES) openNoticeAccess(context) else grant.launch(need) }
    Column {
        Bar("Connecteurs", back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Mascot(Modifier.size(84.dp), Mood.HAPPY)
                Text("Demande, et Groak agit : sur ton téléphone, ou avec les services que tu lui branches.", Modifier.weight(1f), style = fonts.bodyLarge)
            }
            Heading("Ce téléphone")
            Panel {
                Toggle("Agir sur le téléphone", "Tout se passe ici, sans Internet", options.actions) { on -> app.settings.update { it.copy(actions = on) } }
                if (options.actions) faces.forEach { face ->
                    val on = face.tools.none { it in options.phoneOff }
                    val missing = remember(turn, on) { face.need?.takeIf { on && app.phone.missing(face.tools.first { t -> t != "message" && t != "rendez_vous" }, org.json.JSONObject().put("qui", "x")) != null } }
                    Rule()
                    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Badge(face.glyph, on)
                        Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(enabled = on, onClickLabel = "Essayer") { ask(face.example) }.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Text(face.name, style = fonts.titleSmall)
                            Text("« ${face.example} »", style = fonts.bodySmall, color = colors.onSurfaceVariant)
                        }
                        if (missing != null) Small("Autoriser", "Autoriser ${face.name}") { allow(missing) }
                        else Box(Modifier.clip(MaterialTheme.shapes.small).semantics { contentDescription = face.name }.toggleable(on, role = Role.Switch) { app.settings.update { it.copy(phoneOff = if (on) it.phoneOff + face.tools else it.phoneOff - face.tools) } }.padding(6.dp)) { PixelSwitch(on) }
                    }
                }
            }
            Heading("Prêts à brancher")
            Text("Gratuits et sans compte. Groak leur envoie seulement ta demande, et te la montre avant.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
            if (!strong) Text("Il faut un modèle de plus de 2 Go, comme Gemma 4, pour s’en servir.", style = fonts.bodySmall, color = colors.primary)
            READY.forEach { ready ->
                val here = mine.firstOrNull { it.url == ready.url }
                Row(Modifier.fillMaxWidth().tile(colors.surfaceContainer, if (here != null) Leaf else colors.outlineVariant, enabled = here != null, label = "Régler ${ready.name}") { opened = here?.id }.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ready.name, style = fonts.titleMedium)
                        Text(problem?.takeIf { it.first == ready.id }?.second ?: ready.hint, style = fonts.bodySmall, color = if (problem?.first == ready.id) colors.error else colors.onSurfaceVariant)
                    }
                    when {
                        working == ready.id -> Loader(20.dp, Modifier.padding(12.dp))
                        here != null -> Small("Essayer", "Essayer ${ready.name}", here.on) { ask(ready.example) }
                        else -> Small("Brancher", "Brancher ${ready.name}", working == null) { working = ready.id; problem = null; scope.launch {
                            try { app.connectors.add(ready) } catch (e: McpFailure) { problem = ready.id to e.message.orEmpty() } finally { working = null }
                        } }
                    }
                }
            }
            Heading("Tes serveurs MCP")
            val own = mine.filter { c -> READY.none { it.url == c.url } }
            if (own.isEmpty()) Text("Domotique, notes, outils de travail : branche n’importe quel serveur MCP accessible en HTTPS, avec ou sans jeton.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
            own.forEach { c ->
                Row(Modifier.fillMaxWidth().tile(colors.surfaceContainer, if (c.on) Leaf else colors.outlineVariant, label = "Régler ${c.name}") { opened = c.id }.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(c.name, style = fonts.titleMedium); Text("${c.active.size} outil${if (c.active.size > 1) "s" else ""}" + if (c.on) "" else " · en pause", style = fonts.bodySmall, color = colors.onSurfaceVariant) }
                    Mark(Glyph.NEXT, colors.outline, 14.dp)
                }
            }
            Secondary("Ajouter un serveur", Glyph.PLUS) { adding = true }
            Text("Ces serveurs reçoivent ce que tu acceptes d’envoyer et ton adresse IP. Adresses et jetons sont chiffrés. Une discussion privée n’en contacte aucun.", style = fonts.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }
    if (adding) AddServer(app) { made -> adding = false; opened = made }
    mine.firstOrNull { it.id == opened }?.let { ServerSheet(app, it) { opened = null } }
}

@Composable
private fun Badge(glyph: Glyph, on: Boolean) = Box(Modifier.size(34.dp).clip(MaterialTheme.shapes.small).background(if (on) colors.primaryContainer else colors.surfaceVariant), contentAlignment = Alignment.Center) { Mark(glyph, if (on) colors.onPrimaryContainer else colors.outline, 17.dp) }
@Composable
private fun Small(text: String, name: String, enabled: Boolean = true, click: () -> Unit) =
    Row(Modifier.semantics { contentDescription = name }.tile(colors.primaryContainer, enabled = enabled, role = Role.Button, click = click).heightIn(min = 44.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text(text, style = fonts.titleSmall, color = if (enabled) colors.onPrimaryContainer else colors.outline) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddServer(app: MinotApplication, close: (String?) -> Unit) {
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = { close(null) }, sheetState = rememberModalBottomSheetState(true), containerColor = colors.background, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Ajouter un serveur MCP", style = fonts.headlineSmall)
            Field(url, "https://exemple.fr/mcp", { url = it; problem = null }, icon = Glyph.GLOBE, name = "Adresse")
            Field(token, "Jeton, s’il en faut un", { token = it; problem = null }, icon = Glyph.LOCK, name = "Jeton", hidden = true)
            Field(name, "Nom (facultatif)", { name = it }, icon = Glyph.EDIT, name = "Nom")
            Field(about, "À quoi il sert : lumières de la maison…", { about = it }, icon = Glyph.BRAIN, name = "Utilité")
            Text("Plus l’utilité est claire, mieux Groak sait quand s’en servir. Ajoute seulement un serveur en qui tu as confiance.", style = fonts.bodySmall, color = colors.onSurfaceVariant)
            problem?.let { Text(it, style = fonts.bodyMedium, color = colors.error) }
            Primary(if (busy) "Groak interroge le serveur…" else "Brancher", Glyph.PLUG, enabled = !busy && url.isNotBlank()) { busy = true; problem = null; scope.launch {
                try { close(app.connectors.add(url, token, name, about).id) } catch (e: McpFailure) { problem = e.message } finally { busy = false }
            } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerSheet(app: MinotApplication, c: Connector, close: () -> Unit) {
    var removing by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(true), containerColor = colors.background, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(c.name, style = fonts.headlineSmall)
            Text(c.url, style = fonts.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Panel {
                Toggle("Actif", null, c.on) { on -> app.connectors.change(c.id) { it.copy(on = on) } }
                Rule()
                Toggle("Lire sans demander", "Les outils qui modifient quelque chose demandent toujours ton accord", c.trusted) { on -> app.connectors.change(c.id) { it.copy(trusted = on) } }
            }
            Heading("Outils / ${c.tools.size}")
            Panel { c.tools.forEachIndexed { i, t ->
                if (i > 0) Rule()
                Toggle(t.name, t.about.take(120) + if (t.safe) "" else " · Peut modifier", t.name !in c.off) { on -> app.connectors.change(c.id) { it.copy(off = if (on) it.off - t.name else it.off + t.name) } }
            } }
            TextButton(onClick = { removing = true }) { Text("Débrancher ce serveur", color = colors.error) }
        }
    }
    if (removing) Decision("Débrancher ${c.name} ?", "Son adresse et son jeton seront effacés de ce téléphone.", "Débrancher", { removing = false }) { removing = false; app.connectors.remove(c.id); close() }
}

/** La réponse attend cette décision. Rien n’est fait ni envoyé avant. */
@Composable
internal fun GateCard(gate: Gate, answer: (Boolean, Boolean) -> Unit) {
    val touch = rememberTouch()
    val context = LocalContext.current
    val app = context.applicationContext as MinotApplication
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answer(it, false) }
    if (gate.need == NOTICES) androidx.lifecycle.compose.LifecycleResumeEffect(gate) { if (app.phone.missing("notifications") == null) answer(true, false); onPauseOrDispose {} }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer).border(1.dp, Leaf, MaterialTheme.shapes.large).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Mascot(Modifier.size(60.dp), Mood.HELLO); Text(gate.title, style = fonts.titleMedium) }
        gate.detail?.let { Text(it, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(colors.surfaceVariant).padding(12.dp), style = fonts.bodySmall, maxLines = 14, overflow = TextOverflow.Ellipsis) }
        Text(gate.text, style = fonts.bodySmall, color = colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { touch.confirm(); when (gate.need) { null -> answer(true, false); NOTICES -> openNoticeAccess(context); else -> grant.launch(gate.need) } }, colors = ButtonDefaults.buttonColors(Leaf, OnLeaf), shape = MaterialTheme.shapes.medium) { Text(gate.verb) }
            TextButton(onClick = { answer(false, false) }) { Text("Non") }
        }
        if (gate.always) TextButton(onClick = { touch.confirm(); answer(true, true) }, contentPadding = PaddingValues(0.dp)) { Text("Toujours autoriser ce service à lire", style = fonts.bodySmall) }
    }
}

/** Outils utilisés pour une réponse, dépliables : ce qui est parti et ce qui est revenu. */
@Composable
internal fun UseStrip(uses: List<Use>) = Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
    uses.forEach { use ->
        var open by remember(use) { mutableStateOf(false) }
        Column(Modifier.tile(colors.surfaceContainer, if (use.ok) colors.outlineVariant else colors.error, label = "Détail de ${use.tool}") { open = !open }.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Mark(if (!use.ok) Glyph.CLOSE else if (use.connector == "Téléphone") faceOf(use.tool) else Glyph.GLOBE, if (use.ok) colors.primary else colors.error, 15.dp)
                Text(use.connector + " · " + use.tool.replace('_', ' ').replace('-', ' '), Modifier.weight(1f, fill = false), style = fonts.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Mark(if (open) Glyph.DOWN else Glyph.NEXT, colors.outline, 12.dp)
            }
            if (open) {
                Text("Demandé", Modifier.padding(top = 10.dp), style = fonts.labelSmall, color = colors.primary); Text(use.input, style = fonts.bodySmall)
                Text("Reçu", Modifier.padding(top = 8.dp), style = fonts.labelSmall, color = colors.primary); Text(use.output.take(1500), style = fonts.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
