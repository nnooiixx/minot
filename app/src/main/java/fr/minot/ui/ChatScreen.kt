package fr.minot.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.R
import fr.minot.ai.ModelRole

@Composable
fun ChatScreen(
    viewModel: ChatViewModel = viewModel(),
    modelsViewModel: ModelsViewModel = viewModel(),
    onOpenModels: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val modelStates by modelsViewModel.states.collectAsStateWithLifecycle()
    val modelState = modelStates.firstOrNull {
        it.selected && it.model.role == ModelRole.CONVERSATION
    } ?: modelStates.firstOrNull { it.model.id == "qwen-06b" }
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        modelsViewModel.refreshFiles()
        viewModel.refreshModelAvailability()
    }
    LaunchedEffect(modelState?.model?.id, modelState?.downloaded) {
        viewModel.refreshModelAvailability()
    }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MinotHeader(
            kicker = "MINOT LOCAL",
            title = "Assistant",
            subtitle = "Une conversation privée, sans API ni cloud.",
            trailing = {
                MinotPill(
                    if (state.modelReady) "PRÊT" else "LOCAL",
                    containerColor = if (state.modelReady) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (state.modelReady) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
        )
        AssistantModelCard(
            state = state,
            modelState = modelState,
            onDownload = { modelsViewModel.download(it) },
            onCancel = { modelsViewModel.cancel(it) },
            onLoad = viewModel::loadModel,
            onUnload = viewModel::unloadModel,
            onClear = viewModel::clearConversation,
            onOpenModels = onOpenModels,
        )
        state.error?.let { error ->
            MinotMessage(message = error, onDismiss = viewModel::dismissError, isError = true)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.messages.isEmpty()) {
                item {
                    ChatEmptyState(
                        modelReady = state.modelReady,
                        onSuggestion = { suggestion ->
                            if (state.modelReady) {
                                viewModel.send(suggestion)
                            } else {
                                input = suggestion
                            }
                        },
                    )
                }
            }
            items(state.messages, key = { it.id }) { message ->
                ChatMessageBubble(message)
            }
        }
        if (state.isResponding) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        MinotCard(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
            Row(
                modifier = Modifier.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(if (state.modelReady) "Écris à Minot…" else "Démarre le modèle pour discuter")
                    },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                )
                IconButton(
                    onClick = {
                        viewModel.send(input)
                        input = ""
                    },
                    enabled = state.modelReady && !state.isResponding && input.isNotBlank(),
                    modifier = Modifier
                        .size(46.dp)
                        .background(
                            if (state.modelReady && input.isNotBlank()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            CircleShape,
                        ),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_send),
                        contentDescription = "Envoyer",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantModelCard(
    state: ChatUiState,
    modelState: ModelUiState?,
    onDownload: (fr.minot.ai.AiModel) -> Unit,
    onCancel: (fr.minot.ai.AiModel) -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onClear: () -> Unit,
    onOpenModels: () -> Unit,
) {
    MinotCard(
        containerColor = if (state.modelReady) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier.size(38.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MinotPixelMark(Modifier.size(25.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        modelState?.model?.name ?: state.modelName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (state.modelReady) "Moteur actif · inférence sur l’appareil" else "LiteRT-LM · CPU · hors ligne",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (modelState != null) {
                    ModelStatusPill(modelState)
                }
            }
            if (state.modelExperimental || modelState?.model?.experimental == true) {
                Text(
                    "Variante expérimentale · le résultat dépend de ton téléphone",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            when {
                modelState == null -> TextButton(onClick = onOpenModels) {
                    Text("Choisir un modèle dans le catalogue")
                }
                !modelState.downloaded -> {
                    ModelDownloadControls(
                        state = modelState,
                        onDownload = { onDownload(modelState.model) },
                        onCancel = { onCancel(modelState.model) },
                    )
                    TextButton(onClick = onOpenModels) { Text("Comparer les modèles") }
                }
                !state.modelReady -> {
                    Button(
                        onClick = onLoad,
                        enabled = state.modelAvailable && !state.isLoading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_spark),
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.isLoading) "Initialisation…" else "Démarrer l’assistant")
                    }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = onClear,
                            enabled = !state.isResponding,
                        ) {
                            Text("Nouvelle conversation")
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = onUnload,
                            enabled = !state.isResponding,
                        ) {
                            Text("Décharger")
                        }
                    }
                }
            }
            if (state.isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ChatEmptyState(
    modelReady: Boolean,
    onSuggestion: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MinotPixelMark(Modifier.size(44.dp))
        Text(
            "Bonjour, je suis Minot.",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            if (modelReady) {
                "Pose une question ou choisis une idée pour commencer."
            } else {
                "Installe un modèle, puis démarre-le pour commencer à discuter."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            SuggestionChip(
                onClick = { onSuggestion("Aide-moi à écrire un message") },
                label = { Text("Écrire") },
            )
            SuggestionChip(
                onClick = { onSuggestion("Explique-moi une idée simplement") },
                label = { Text("Comprendre") },
            )
        }
    }
}

@Composable
private fun ChatMessageBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!message.fromUser) {
            Box(
                modifier = Modifier
                    .padding(end = 7.dp, bottom = 4.dp)
                    .size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                MinotPixelMark(Modifier.size(21.dp))
            }
        }
        Card(
            modifier = Modifier.widthIn(max = 330.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (message.fromUser) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                contentColor = if (message.fromUser) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp)) {
                Text(
                    if (message.fromUser) "TOI" else "MINOT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.size(4.dp))
                Text(message.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
