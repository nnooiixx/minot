package fr.minot.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.MinotApplication
import fr.minot.ui.theme.Ember

@Composable
fun MemoryPage(app: MinotApplication, threads: Int, busy: Boolean, forgetAll: () -> Unit, back: () -> Unit) {
    val facts by app.facts.facts.collectAsStateWithLifecycle()
    val options by app.settings.options.collectAsStateWithLifecycle()
    var fresh by remember { mutableStateOf("") }
    var clearing by remember { mutableIntStateOf(0) }
    Column {
        Bar("Mémoire", back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Pixel(Sprite.TREE, Modifier.size(40.dp))
                Text("Tout reste sur ce téléphone, chiffré avec une clé protégée par Android. Les modèles lisent ces informations uniquement en local.",
                    style = fonts.bodyMedium, color = colors.onSurfaceVariant)
            }
            Toggle("Retenir ce que je demande", "« Retiens que… », « Je m’appelle… », « Désormais… »", options.memory) { on -> app.settings.update { it.copy(memory = on) } }
            Toggle("Résumer les longues discussions", "Pour garder le fil quand tout ne tient plus", options.summaries) { on -> app.settings.update { it.copy(summaries = on) } }
            HorizontalDivider(color = colors.outlineVariant)
            Caption("Ce que Minot sait de toi  /  ${facts.size}")
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surface).border(1.dp, colors.outlineVariant, MaterialTheme.shapes.medium)
                .padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(fresh, { fresh = it.take(240) }, Modifier.weight(1f).padding(vertical = 13.dp), textStyle = fonts.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(Ember)) { field ->
                    Box { if (fresh.isEmpty()) Text("Ajouter une information", style = fonts.bodyLarge, color = colors.onSurfaceVariant); field() }
                }
                Action(Glyph.PLUS, "Ajouter", fresh.isNotBlank()) { app.facts.add(fresh); fresh = "" }
            }
            if (facts.isEmpty()) Text("Rien pour l’instant.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
            facts.asReversed().forEach { fact ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fact.text, Modifier.weight(1f), style = fonts.bodyLarge)
                    Action(Glyph.TRASH, "Oublier « ${fact.text} »", tint = colors.onSurfaceVariant) { app.facts.remove(fact.id) }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            RemindersSection(app)
            HorizontalDivider(color = colors.outlineVariant)
            BackupSection(app)
            HorizontalDivider(color = colors.outlineVariant)
            if (facts.isNotEmpty()) TextButton(onClick = { clearing = 1 }) { Text("Tout oublier", color = colors.error) }
            if (threads > 0) TextButton(onClick = { clearing = 2 }, enabled = !busy) { Text("Supprimer les $threads discussion(s)", color = colors.error) }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (clearing == 1) Decision("Tout oublier ?", "Les informations retenues seront effacées. Tes discussions restent.", "Oublier", { clearing = 0 }) { app.facts.clear(); clearing = 0 }
    if (clearing == 2) Decision("Supprimer toutes les discussions ?", "Elles seront effacées du téléphone avec leurs photos et documents. Cette action est définitive.", "Supprimer", { clearing = 0 }) { forgetAll(); clearing = 0 }
}

@Composable
internal fun Toggle(label: String, detail: String?, on: Boolean, change: (Boolean) -> Unit) {
    val touch = rememberTouch()
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { touch.tick(); change(it) }.heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = fonts.titleMedium)
            if (detail != null) Text(detail, style = fonts.bodySmall, color = colors.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}
