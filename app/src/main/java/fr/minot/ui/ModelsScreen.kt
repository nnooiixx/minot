package fr.minot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale

@Composable
fun ModelsScreen(viewModel: ModelsViewModel = viewModel()) {
    val states by viewModel.states.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Modèles locaux", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Les téléchargements sont facultatifs. L’inférence reste ensuite sur l’appareil.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Cœur Rust : ${viewModel.rustVersion}", style = MaterialTheme.typography.bodySmall)
            }
        }
        items(states, key = { it.model.id }) { state ->
            ModelCard(
                state = state,
                onDownload = { viewModel.download(state.model) },
                onDelete = { viewModel.delete(state.model) },
            )
        }
    }
}

@Composable
private fun ModelCard(
    state: ModelUiState,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(state.model.name, style = MaterialTheme.typography.titleLarge)
            Text(state.model.description)
            Text(
                "Taille : ${formatSize(state.model.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (state.downloaded) "Disponible hors ligne" else "Non téléchargé",
                color = if (state.downloaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.downloading) {
                LinearProgressIndicator(
                    progress = { state.progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${state.progress} %")
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onDownload,
                    enabled = !state.downloaded && !state.downloading,
                ) {
                    Text(if (state.downloading) "Téléchargement…" else "Télécharger")
                }
                if (state.downloaded) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = !state.downloading,
                    ) {
                        Text("Supprimer")
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer le modèle ?") },
            text = { Text("Fermez l’assistant avant de supprimer un modèle actuellement chargé.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Annuler") }
            },
        )
    }
}

private fun formatSize(bytes: Long): String =
    String.format(Locale.FRANCE, "%.1f Mio", bytes / 1_048_576.0)
