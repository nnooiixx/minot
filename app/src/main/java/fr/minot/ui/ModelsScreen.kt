package fr.minot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.R
import fr.minot.ai.ModelRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ModelFilter(val label: String) {
    ALL("Tous"),
    TRANSCRIPTION("Transcription"),
    CONVERSATION("Assistant"),
}

@Composable
fun ModelsScreen(viewModel: ModelsViewModel = viewModel()) {
    val states by viewModel.states.collectAsStateWithLifecycle()
    val catalogState by viewModel.catalogState.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(ModelFilter.ALL) }
    var pendingLargeModel by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingState = states.firstOrNull { it.model.id == pendingLargeModel }

    LaunchedEffect(Unit) {
        viewModel.refreshFiles()
        viewModel.refreshCatalog()
    }

    val filteredStates = states.filter { state ->
        when (filter) {
            ModelFilter.ALL -> true
            ModelFilter.TRANSCRIPTION -> state.model.role == ModelRole.TRANSCRIPTION
            ModelFilter.CONVERSATION -> state.model.role == ModelRole.CONVERSATION
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MinotHeader(
                kicker = "IA EMBARQUÉE",
                title = "Modèles",
                subtitle = "Un catalogue qui évolue, des capacités qui restent sur ton téléphone.",
                trailing = {
                    IconButton(onClick = { viewModel.refreshCatalog(force = true) }) {
                        Icon(
                            painterResource(R.drawable.ic_refresh),
                            contentDescription = "Actualiser le catalogue",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )
        }
        item {
            CatalogStatusCard(
                state = catalogState,
                modelCount = states.size,
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ModelFilter.entries) { entry ->
                    FilterChip(
                        selected = filter == entry,
                        onClick = { filter = entry },
                        label = { Text(entry.label) },
                        shape = MaterialTheme.shapes.small,
                    )
                }
            }
        }
        items(filteredStates, key = { it.model.id }) { state ->
            ModelCatalogCard(
                state = state,
                onDownload = {
                    if (state.model.sizeBytes >= LARGE_MODEL_BYTES) {
                        pendingLargeModel = state.model.id
                    } else {
                        viewModel.download(state.model)
                    }
                },
                onCancel = { viewModel.cancel(state.model) },
                onDelete = { viewModel.delete(state.model) },
                onSelect = { viewModel.select(state.model) },
            )
        }
        item {
            Text(
                "Les modèles communautaires sont détectés automatiquement. Leur compatibilité dépend du téléphone et de la version de LiteRT-LM.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }

    if (pendingState != null) {
        AlertDialog(
            onDismissRequest = { pendingLargeModel = null },
            title = { Text("Téléchargement volumineux") },
            text = {
                Text(
                    "${pendingState.model.name} occupe ${formatBytes(pendingState.model.sizeBytes)}. " +
                        "Prévois aussi environ ${formatBytes(pendingState.model.recommendedRamBytes)} de RAM disponible pour l’utiliser.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.download(pendingState.model)
                        pendingLargeModel = null
                    },
                ) {
                    Text("Télécharger")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLargeModel = null }) { Text("Annuler") }
            },
        )
    }
}

@Composable
private fun CatalogStatusCard(
    state: CatalogUiState,
    modelCount: Int,
) {
    MinotCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_shield),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(26.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "$modelCount modèles dans le catalogue",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    when {
                        state.refreshing -> "Synchronisation avec Hugging Face…"
                        state.error != null -> "Mode local · ${state.error}"
                        state.updatedAt > 0L -> "À jour · ${formatCatalogDate(state.updatedAt)}"
                        else -> "Catalogue local prêt · synchronisation à la prochaine ouverture"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (state.refreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun ModelCatalogCard(
    state: ModelUiState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSelect: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    MinotCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(
                            if (state.model.role == ModelRole.TRANSCRIPTION) {
                                R.drawable.ic_mic
                            } else {
                                R.drawable.ic_chat
                            },
                        ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(25.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(state.model.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        state.model.format,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ModelStatusPill(state)
            }
            state.model.badge?.let { badge ->
                MinotPill(
                    badge,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                state.model.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    formatBytes(state.model.sizeBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "RAM conseillée · ${formatBytes(state.model.recommendedRamBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                state.model.source,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.model.experimental) {
                Text(
                    "Expérimental · compatibilité à valider sur ton appareil",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (state.model.sizeBytes >= LARGE_MODEL_BYTES) {
                Text(
                    "Fichier volumineux · vérifie l’espace de stockage avant de continuer",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            ModelDownloadControls(
                state = state,
                onDownload = onDownload,
                onCancel = onCancel,
            )
            if (state.downloaded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.selected) {
                        MinotPill(
                            "MODÈLE ACTIF",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            leading = {
                                Icon(
                                    painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                            },
                        )
                    } else {
                        OutlinedButton(
                            onClick = onSelect,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text("Utiliser ce modèle")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { confirmDelete = true }) {
                        Icon(
                            painterResource(R.drawable.ic_trash),
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(5.dp))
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
            text = {
                Text(
                    if (state.selected) {
                        "Ce modèle est actif. Minot utilisera le modèle par défaut après sa suppression."
                    } else {
                        "Le fichier sera supprimé de ton téléphone. Tu pourras le retélécharger plus tard."
                    },
                )
            },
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

private const val LARGE_MODEL_BYTES = 2_147_483_648L

private fun formatCatalogDate(timestamp: Long): String =
    SimpleDateFormat("dd MMM · HH:mm", Locale.FRANCE).format(Date(timestamp))
