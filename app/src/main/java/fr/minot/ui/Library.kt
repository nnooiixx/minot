package fr.minot.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.minot.memory.Hit
import fr.minot.memory.search
import fr.minot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

internal fun age(updated: Long, now: Long = System.currentTimeMillis()): String {
    val today = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val day = 86_400_000L
    return when {
        updated >= today -> "Aujourd’hui"
        updated >= today - day -> "Hier"
        updated >= today - 7 * day -> "Cette semaine"
        updated >= today - 31 * day -> "Ce mois-ci"
        else -> "Plus ancien"
    }
}

/** Heure du jour, puis jour de la semaine, puis date : juste assez pour s’y retrouver. */
internal fun moment(updated: Long, now: Long = System.currentTimeMillis()): String {
    val form = when (age(updated, now)) { "Aujourd’hui", "Hier" -> "HH:mm"; "Cette semaine" -> "EEEE"; else -> "d MMM" }
    return java.text.SimpleDateFormat(form, java.util.Locale.FRANCE).format(java.util.Date(updated))
}

@Composable
internal fun LibraryDrawer(state: ChatUiState, busy: Boolean, shown: Boolean, open: (Long?) -> Unit, private: () -> Unit, delete: (Long) -> Unit, rename: (Long, String) -> Unit, pin: (Long, Boolean) -> Unit,
                           documents: () -> Unit, models: () -> Unit, memory: () -> Unit, settings: () -> Unit, close: () -> Unit) {
    var deleting by remember { mutableStateOf<Long?>(null) }
    var naming by remember { mutableStateOf<Long?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun act(thread: ThreadData, glyph: Glyph) { when (glyph) {
        Glyph.PIN -> pin(thread.id, !thread.pinned); Glyph.EDIT -> naming = thread.id; Glyph.TRASH -> deleting = thread.id
        else -> shareText(context, thread.messages.joinToString("\n\n") { (if (it.fromUser) "Moi : " else "Groak : ") + fr.minot.voice.plainText(it.text) })
    } }
    var query by remember { mutableStateOf("") }
    // Le champ n’existe qu’après un appui sur « Rechercher » : ouvrir le menu ne peut donc pas appeler le clavier.
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (!shown) { searching = false; query = ""; naming = null } }
    var near by remember { mutableStateOf<List<Hit>>(emptyList()) }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as fr.minot.MinotApplication
    val groups = remember(state.recent, shown) { state.recent.sortedByDescending { it.pinned }.groupBy { if (it.pinned) "Épinglées" else age(it.updated) } }
    val hits by produceState<List<Hit>?>(null, query, state.recent) {
        near = emptyList()
        if (query.isBlank()) { value = null; return@produceState }
        delay(120)
        val exact = withContext(Dispatchers.Default) { search(state.recent, query) }
        value = exact
        delay(250)
        near = app.finder.near(state.recent, query, exact.map { it.thread.id }.toSet())
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(MaterialTheme.shapes.medium).background(colors.primaryContainer), contentAlignment = Alignment.BottomCenter) {
                if (shown) Mascot(Modifier.padding(bottom = 6.dp).size(54.dp), if (state.recent.isEmpty()) Mood.SLEEPY else Mood.IDLE)
            }
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Text("Groak", style = fonts.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mark(Glyph.LOCK, colors.onSurfaceVariant, 11.dp)
                    Text(state.recent.size.let { if (it == 0) "Rien ne sort d’ici" else if (it == 1) "1 discussion chiffrée" else "$it discussions chiffrées" }, style = fonts.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Action(Glyph.CLOSE, "Fermer le menu", perform = close)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).tile(if (busy) colors.surfaceVariant else Leaf, enabled = !busy, role = Role.Button) { open(null) }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Mark(Glyph.PLUS, if (busy) colors.outline else OnLeaf, 16.dp); Text("Nouvelle", style = fonts.titleSmall, color = if (busy) colors.outline else OnLeaf) }
            Secondary("Privée", Glyph.LOCK, Modifier.weight(1f), !busy, private)
        }
        if (searching) Field(query, "Un mot, une idée…", { query = it.take(100) }, icon = Glyph.SEARCH, name = "Rechercher dans les discussions", grab = true) { Action(Glyph.CLOSE, "Effacer la recherche") { query = ""; searching = false } }
        else if (state.recent.isNotEmpty()) Row(Modifier.fillMaxWidth().tile(colors.surfaceContainer, colors.outlineVariant, role = Role.Button) { searching = true }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) { Mark(Glyph.SEARCH, colors.onSurfaceVariant, 17.dp); Text("Rechercher", style = fonts.bodyLarge, color = colors.onSurfaceVariant) }
        LazyColumn(Modifier.weight(1f).padding(top = 6.dp), contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val found = hits
            if (query.isNotBlank()) {
                if (found?.isEmpty() == true && near.isEmpty()) item { Text("Aucun résultat", Modifier.padding(vertical = 12.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant) }
                items(found.orEmpty(), key = { it.thread.id }) { hit -> ThreadRow(hit.thread, hit.snippet, state, busy, open) { act(hit.thread, it) } }
                if (near.isNotEmpty()) item(key = "sens") { Box(Modifier.padding(top = 10.dp, bottom = 4.dp)) { Caption("Proches par le sens") } }
                items(near, key = { it.thread.id }) { hit -> ThreadRow(hit.thread, hit.snippet, state, busy, open) { act(hit.thread, it) } }
            } else {
                if (state.recent.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(top = 40.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Tout est calme.", style = fonts.titleMedium)
                        Text("Tes discussions s’afficheront ici.", Modifier.padding(top = 4.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
                groups.forEach { (label, threads) ->
                    item(key = label) { Heading(label, Modifier.padding(top = 4.dp, bottom = 5.dp)) }
                    items(threads, key = { it.id }) { thread ->
                        if (naming == thread.id) {
                            var name by remember { mutableStateOf(thread.title) }
                            Field(name, "Nom de la discussion", { name = it.take(72) }, Modifier.padding(vertical = 4.dp), name = "Nom de la discussion", grab = true) { Action(Glyph.CHECK, "Enregistrer le nom", tint = colors.primary) { rename(thread.id, name); naming = null } }
                        } else ThreadRow(thread, null, state, busy, open) { act(thread, it) }
                    }
                }
            }
        }
        state.problem?.let { Text(it, Modifier.padding(vertical = 8.dp), color = colors.error, style = fonts.bodySmall) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).height(IntrinsicSize.Min).clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer).border(1.dp, colors.outlineVariant, MaterialTheme.shapes.medium)) {
            Place(Glyph.BOOKS, "Documents", documents); Place(Glyph.MODELS, "Modèles", models); Place(Glyph.BRAIN, "Mémoire", memory); Place(Glyph.SETTINGS, "Réglages", settings)
        }
    }
    deleting?.let { key -> Decision("Supprimer cet échange ?", "La conversation, ses photos et ses documents seront effacés du téléphone.", "Supprimer", { deleting = null }) {
        delete(key); deleting = null
    } }
}

@Composable
private fun RowScope.Place(glyph: Glyph, name: String, go: () -> Unit) = Column(Modifier.weight(1f).fillMaxHeight().tile(shape = RectangleShape, role = Role.Button, click = go).padding(vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) { Mark(glyph, colors.primary, 20.dp); Text(name, style = fonts.labelSmall, maxLines = 1) }

@Composable
private fun ThreadRow(thread: ThreadData, snippet: String?, state: ChatUiState, busy: Boolean, open: (Long?) -> Unit, act: (Glyph) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val here = thread.id == state.current.id
    val touch = rememberTouch()
    val subject = remember(thread.id, thread.messages.size) { thread.subject() }
    val preview = remember(thread.id, thread.messages.size) { thread.messages.lastOrNull { !it.fromUser }?.text?.take(400)?.let { fr.minot.voice.plainText(it).replace(Regex("\\s+"), " ").trim() }.orEmpty() }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(if (here) colors.primaryContainer else Color.Transparent)
        .combinedClickable(enabled = !busy, onLongClickLabel = "Options", onLongClick = { touch.tick(); menu = true }) { open(thread.id) }.padding(start = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(if (here) colors.background else colors.surfaceVariant), contentAlignment = Alignment.Center) { Pixel(subject.art, Modifier.size(28.dp)) }
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(thread.title.replaceFirstChar(Char::uppercase), style = fonts.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (thread.pinned) Mark(Glyph.PIN, colors.primary, 11.dp)
                Text(moment(thread.updated) + (snippet ?: preview).let { if (it.isBlank()) "" else " · $it" }, style = fonts.bodySmall, color = colors.onSurfaceVariant, maxLines = if (snippet != null) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            Action(Glyph.MORE, "Options de la discussion", !busy, colors.onSurfaceVariant.copy(alpha = .6f)) { menu = true }
            DropdownMenu(menu, { menu = false }, containerColor = colors.surfaceContainer, shape = MaterialTheme.shapes.medium) {
                listOf(Glyph.PIN to if (thread.pinned) "Désépingler" else "Épingler", Glyph.EDIT to "Renommer", Glyph.SHARE to "Partager", Glyph.TRASH to "Supprimer").forEach { (glyph, label) ->
                    val ink = if (glyph == Glyph.TRASH) colors.error else colors.onSurface
                    DropdownMenuItem({ Text(label, style = fonts.titleSmall, color = ink) }, { menu = false; act(glyph) }, leadingIcon = { Mark(glyph, ink, 17.dp) })
                }
            }
        }
    }
}
