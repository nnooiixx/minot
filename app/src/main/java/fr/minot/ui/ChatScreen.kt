package fr.minot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ChatScreen(viewModel: ChatViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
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
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Assistant local", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Conversation avec Qwen3 0.6B, sans API ni cloud.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = viewModel::loadModel,
                enabled = state.modelAvailable && !state.modelReady && !state.isLoading,
            ) {
                Text(if (state.modelReady) "Modèle chargé" else "Charger le modèle")
            }
            TextButton(
                onClick = viewModel::clearConversation,
                enabled = state.modelReady && !state.isResponding,
            ) {
                Text("Nouvelle conversation")
            }
        }
        if (state.modelReady) {
            TextButton(
                onClick = viewModel::unloadModel,
                enabled = !state.isResponding,
            ) {
                Text("Décharger le modèle")
            }
        }
        if (!state.modelAvailable) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Téléchargez Qwen3 0.6B dans l’onglet Modèles avant de charger l’assistant.",
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (state.isLoading || state.isResponding) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.messages.isEmpty()) {
                item {
                    Text(
                        "Posez une question une fois le modèle chargé.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.messages, key = { it.id }) { message ->
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (message.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Card(modifier = Modifier.widthIn(max = 340.dp)) {
                        Text(
                            message.text,
                            modifier = Modifier.padding(12.dp),
                            color = if (message.fromUser) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Votre message") },
                maxLines = 4,
            )
            Button(
                onClick = {
                    viewModel.send(input)
                    input = ""
                },
                enabled = state.modelReady && !state.isResponding && input.isNotBlank(),
            ) {
                Text("Envoyer")
            }
        }
    }
}
