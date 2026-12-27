package fr.minot.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.minot.memory.Hit
import fr.minot.memory.search
import fr.minot.ui.theme.Ember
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

@Composable
internal fun LibraryDrawer(state: ChatUiState, busy: Boolean, open: (Long?) -> Unit, private: () -> Unit, delete: (Long) -> Unit,
                           documents: () -> Unit, models: () -> Unit, memory: () -> Unit, settings: () -> Unit, close: () -> Unit) {
    var deleting by remember { mutableStateOf<Long?>(null) }
    var query by remember { mutableStateOf("") }
    var near by remember { mutableStateOf<List<Hit>>(emptyList()) }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as fr.minot.MinotApplication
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
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Pixel(Sprite.MINOT, Modifier.size(38.dp))
            Text("Minot", Modifier.weight(1f).padding(start = 10.dp), style = fonts.headlineSmall)
            Action(Glyph.CLOSE, "Fermer le menu", perform = close)
        }
        Primary("Nouvelle discussion", Glyph.PLUS, !busy) { open(null) }
        TextButton(onClick = private, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Mark(Glyph.LOCK, if (busy) colors.outline else colors.primary, 15.dp)
            Text("Discussion privée", Modifier.padding(start = 9.dp))
        }
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceVariant).heightIn(min = 46.dp).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Mark(Glyph.SEARCH, colors.onSurfaceVariant, 17.dp)
            BasicTextField(query, { query = it.take(100) }, Modifier.weight(1f).semantics { contentDescription = "Rechercher dans les discussions" }.padding(horizontal = 11.dp, vertical = 11.dp), singleLine = true,
                textStyle = fonts.bodyMedium.copy(color = colors.onSurface), cursorBrush = SolidColor(Ember)) { field ->
                Box { if (query.isEmpty()) Text("Rechercher dans les discussions", style = fonts.bodyMedium, color = colors.onSurfaceVariant); field() }
            }
            if (query.isNotEmpty()) Action(Glyph.CLOSE, "Effacer la recherche") { query = "" }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            val found = hits
            if (query.isNotBlank()) {
                if (found?.isEmpty() == true && near.isEmpty()) item { Text("Aucun résultat", Modifier.padding(vertical = 12.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant) }
                items(found.orEmpty(), key = { it.thread.id }) { hit -> ThreadRow(hit.thread, hit.snippet, state, busy, open) { deleting = hit.thread.id } }
                if (near.isNotEmpty()) item(key = "sens") { Box(Modifier.padding(top = 10.dp, bottom = 4.dp)) { Caption("Proches par le sens") } }
                items(near, key = { it.thread.id }) { hit -> ThreadRow(hit.thread, hit.snippet, state, busy, open) { deleting = hit.thread.id } }
            } else {
                if (state.recent.isEmpty()) item {
                    Text("Tes discussions s’afficheront ici.", Modifier.padding(vertical = 12.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                }
                state.recent.groupBy { age(it.updated) }.forEach { (label, threads) ->
                    item(key = label) { Box(Modifier.padding(top = 10.dp, bottom = 4.dp)) { Caption(label) } }
                    items(threads, key = { it.id }) { thread -> ThreadRow(thread, null, state, busy, open) { deleting = thread.id } }
                }
            }
        }
        Text(state.problem ?: "Conservées et chiffrées sur ce téléphone.", color = if (state.problem != null) colors.error else colors.onSurfaceVariant, style = fonts.bodySmall,
            modifier = Modifier.padding(vertical = 10.dp))
        HorizontalDivider(color = colors.outlineVariant)
        OptionRow(Glyph.BOOKS, "Documents", click = documents)
        OptionRow(Glyph.MODELS, "Modèles", click = models)
        OptionRow(Glyph.BRAIN, "Mémoire", click = memory)
        OptionRow(Glyph.SETTINGS, "Réglages", click = settings)
    }
    deleting?.let { key -> Decision("Supprimer cet échange ?", "La conversation, ses photos et ses documents seront effacés du téléphone.", "Supprimer", { deleting = null }) {
        delete(key); deleting = null
    } }
}

@Composable
private fun ThreadRow(thread: ThreadData, snippet: String?, state: ChatUiState, busy: Boolean, open: (Long?) -> Unit, delete: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (thread.id == state.current.id) colors.surfaceVariant else colors.background)
        .clickable(enabled = !busy) { open(thread.id) }.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
            Text(thread.title, style = fonts.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (snippet != null) Text(snippet, style = fonts.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Action(Glyph.TRASH, "Supprimer la discussion", !busy, colors.onSurfaceVariant, perform = delete)
    }
}
