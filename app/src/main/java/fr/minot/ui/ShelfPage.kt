package fr.minot.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.MinotApplication
import fr.minot.actions.*
import fr.minot.docs.Doc
import fr.minot.docs.Shelf
import fr.minot.ui.theme.Ember

internal val DOCUMENT_TYPES = arrayOf("application/pdf", "text/*", "application/json", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "image/*")

@Composable
fun ShelfPage(app: MinotApplication, meaning: ModelUiState?, fetch: () -> Unit, pause: () -> Unit, back: () -> Unit) {
    val docs by app.shelf.docs.collectAsStateWithLifecycle()
    val reading by app.shelf.reading.collectAsStateWithLifecycle()
    val problem by app.shelf.problem.collectAsStateWithLifecycle()
    val working by app.finder.working.collectAsStateWithLifecycle()
    val options by app.settings.options.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Doc?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) app.shelf.add(it) }
    Column {
        Bar("Documents", back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Garde ici les documents que Minot doit pouvoir consulter dans toutes tes discussions. Leur texte est chiffré sur ce téléphone.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
            }
            item { Toggle("Chercher ici à chaque question", "Le bouton « Docs » du chat fait la même chose", options.shelf) { on -> app.settings.update { it.copy(shelf = on) } } }
            item { Primary("Ajouter des documents", Glyph.PLUS, docs.size + reading < Shelf.LIMIT) { pick.launch(DOCUMENT_TYPES) } }
            if (reading > 0) item { Busy(if (reading == 1) "Lecture d’un document…" else "Lecture de $reading documents…") }
            problem?.let { text -> item { Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = fonts.bodyMedium, color = colors.error)
                Action(Glyph.CLOSE, "Fermer l’erreur") { app.shelf.clearProblem() }
            } } }
            item { Caption("Bibliothèque  /  ${docs.size}") }
            if (docs.isEmpty() && reading == 0) item { Text("Aucun document pour l’instant. PDF, Word, texte et photos de documents sont acceptés.", style = fonts.bodyMedium, color = colors.onSurfaceVariant) }
            items(docs.asReversed(), key = { it.id }) { doc ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Mark(Glyph.FILE, colors.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(doc.name, style = fonts.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text((if (doc.pages > 1) "${doc.pages} pages · " else "") + "environ ${(doc.size / 6).coerceAtLeast(1)} mots", style = fonts.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Action(Glyph.TRASH, "Retirer ${doc.name}", tint = colors.onSurfaceVariant) { removing = doc }
                }
            }
            meaning?.let { item { HorizontalDivider(color = colors.outlineVariant); Spacer(Modifier.height(12.dp)); Sense(it, working, fetch, pause); Spacer(Modifier.height(24.dp)) } }
        }
    }
    removing?.let { doc -> Decision("Retirer ce document ?", "« ${doc.name} » quitte la bibliothèque de Minot. Le fichier d’origine n’est pas touché.", "Retirer", { removing = null }) { app.shelf.remove(doc); removing = null } }
}

@Composable
private fun Busy(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text(text, style = fonts.bodyMedium)
}

/** Modèle facultatif : sans lui, la recherche se fait par mots. */
@Composable
private fun Sense(item: ModelUiState, working: Boolean, fetch: () -> Unit, pause: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Caption("Recherche par le sens")
    Text(if (item.downloaded) "Active, dans tes documents et tes discussions. « Repas sans viande » retrouve « végétarien »."
        else "Aujourd’hui, Minot cherche les mots exacts. Avec ce modèle facultatif, « repas sans viande » retrouve « végétarien ».", style = fonts.bodyMedium)
    item.error?.let { Text(it, style = fonts.bodySmall, color = colors.error) }
    when {
        item.downloading -> { Meter(item.progress); OptionRow(Glyph.PAUSE, "Mettre en pause", if (item.waiting) "En attente du réseau" else "${item.progress} %", click = pause) }
        !item.downloaded -> OptionRow(Glyph.DOWNLOAD, if (item.downloadedBytes > 0) "Reprendre le téléchargement" else "Télécharger", formatBytes(item.model.sizeBytes), click = fetch)
        working -> Busy("Analyse de tes textes…")
    }
}

@Composable
internal fun ShelfSwitch(on: Boolean, enabled: Boolean, change: (Boolean) -> Unit) = Box(Modifier.heightIn(min = 48.dp).padding(end = 6.dp).clip(CircleShape)
    .semantics { contentDescription = "Chercher dans mes documents" }.toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = change), contentAlignment = Alignment.Center) {
    val ink = if (on) Color(0xFF251408) else colors.onSurface
    Row(Modifier.background(if (on) Ember else Color.Transparent, CircleShape).border(1.dp, if (on) Ember else colors.outlineVariant, CircleShape).padding(vertical = 8.dp, horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Mark(Glyph.BOOKS, ink, 17.dp); Text("Docs", style = fonts.titleSmall, color = ink) }
}

/** Rien n’est fait sur le téléphone avant cet accord. */
@Composable
internal fun ActionConsent(ask: ActionAsk, answer: (Boolean) -> Unit, discuss: (() -> Unit)? = null) {
    val touch = rememberTouch()
    val notices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answer(true) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(colors.surfaceContainer).border(1.dp, Ember, MaterialTheme.shapes.large).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Mark(if (ask.action is PhoneAction.Message) Glyph.EDIT else Glyph.CLOCK, colors.primary)
            Text(ask.action.question(), style = fonts.titleMedium)
        }
        Text(ask.action.detail(), style = fonts.bodySmall, color = colors.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                touch.confirm()
                val missing = ask.action is PhoneAction.Remind && android.os.Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                if (missing) notices.launch(android.Manifest.permission.POST_NOTIFICATIONS) else answer(true)
            }, colors = ButtonDefaults.buttonColors(Ember, Color(0xFF251408))) { Text(if (ask.action is PhoneAction.Message || ask.action is PhoneAction.Event) "Préparer" else "Confirmer") }
            TextButton(onClick = { answer(false) }) { Text("Annuler") }
        }
        if (discuss != null) TextButton(onClick = discuss, contentPadding = PaddingValues(0.dp)) { Text("Ce n’est pas ça, réponds-moi", style = fonts.bodySmall) }
    }
}

@Composable
internal fun RemindersSection(app: MinotApplication) {
    val list by app.reminders.list.collectAsStateWithLifecycle()
    val options by app.settings.options.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    Caption("Rappels  /  ${list.size}")
    Toggle("Proposer des actions", "Minuteur, rappel, agenda, brouillon de message", options.actions) { on -> app.settings.update { it.copy(actions = on) } }
    if (list.isEmpty()) Text("Écris par exemple : « Rappelle-moi demain à 9 h d’appeler Paul ».", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
    list.forEach { reminder ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(reminder.text, style = fonts.bodyLarge); Text(spell(reminder.at), style = fonts.bodySmall, color = colors.onSurfaceVariant) }
            Action(Glyph.TRASH, "Annuler le rappel « ${reminder.text} »", tint = colors.onSurfaceVariant) { app.reminders.remove(reminder.id) }
        }
    }
    if (list.isNotEmpty() && !app.reminders.exact && android.os.Build.VERSION.SDK_INT >= 31)
        OptionRow(Glyph.CLOCK, "Rappels à l’heure exacte", "Android demande ton accord. Sinon, quelques minutes de retard sont possibles.") {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName))) }
        }
}
