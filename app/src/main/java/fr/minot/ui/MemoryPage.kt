package fr.minot.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.MinotApplication
import fr.minot.ui.theme.*

@Composable
fun MemoryPage(app: MinotApplication, threads: Int, busy: Boolean, forgetAll: () -> Unit, back: () -> Unit) {
    val facts by app.facts.facts.collectAsStateWithLifecycle()
    val options by app.settings.options.collectAsStateWithLifecycle()
    var fresh by remember { mutableStateOf("") }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var clearing by remember { mutableIntStateOf(0) }
    Column {
        Bar("Mémoire", back)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { Choices(listOf("Souvenirs", "Rappels", "Données"), tab) { tab = it } }
        key(tab) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                0 -> {
                    Field(fresh, "Ajouter une information", { fresh = it.take(240) }) { Action(Glyph.PLUS, "Ajouter", fresh.isNotBlank()) { app.facts.add(fresh); fresh = "" } }
                    Heading("Ce que Minot sait de toi / ${facts.size}")
                    if (facts.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Mascot(Modifier.size(120.dp), Mood.LISTENING)
                        Text("Dis-moi « Retiens que… » dans une discussion.", Modifier.padding(top = 10.dp), style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                    } else Panel { facts.asReversed().forEachIndexed { i, fact ->
                        if (i > 0) Rule()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fact.text, Modifier.weight(1f).padding(vertical = 10.dp), style = fonts.bodyLarge)
                            Action(Glyph.TRASH, "Oublier « ${fact.text} »", tint = colors.onSurfaceVariant) { app.facts.remove(fact.id) }
                        }
                    } }
                    Panel {
                        Toggle("Retenir ce que je demande", "« Retiens que… », « Je m’appelle… », « Désormais… »", options.memory) { on -> app.settings.update { it.copy(memory = on) } }
                        Rule()
                        Toggle("Résumer les longues discussions", "Pour garder le fil quand tout ne tient plus", options.summaries) { on -> app.settings.update { it.copy(summaries = on) } }
                    }
                }
                1 -> RemindersSection(app)
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Mascot(Modifier.size(74.dp), Mood.READING)
                        Text("Tout reste sur ce téléphone, chiffré avec une clé protégée par Android.", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    BackupSection(app)
                    if (facts.isNotEmpty() || threads > 0) Heading("Effacer")
                    if (facts.isNotEmpty()) TextButton(onClick = { clearing = 1 }, shape = MaterialTheme.shapes.small) { Text("Tout oublier", color = colors.error) }
                    if (threads > 0) TextButton(onClick = { clearing = 2 }, enabled = !busy, shape = MaterialTheme.shapes.small) { Text(if (threads == 1) "Supprimer la discussion" else "Supprimer les $threads discussions", color = colors.error) }
                }
            }
            Spacer(Modifier.height(24.dp))
        } }
    }
    if (clearing == 1) Decision("Tout oublier ?", "Les informations retenues seront effacées. Tes discussions restent.", "Oublier", { clearing = 0 }) { app.facts.clear(); clearing = 0 }
    if (clearing == 2) Decision("Supprimer toutes les discussions ?", "Elles seront effacées du téléphone avec leurs photos et documents. Cette action est définitive.", "Supprimer", { clearing = 0 }) { forgetAll(); clearing = 0 }
}

