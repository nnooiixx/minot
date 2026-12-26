package fr.minot.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.BuildConfig
import fr.minot.R
import fr.minot.ai.ModelRole
import fr.minot.data.NoteEntity
import fr.minot.ui.theme.MinotPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotesScreen(
    viewModel: NotesViewModel = viewModel(),
    modelsViewModel: ModelsViewModel = viewModel(),
    onOpenModels: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val modelStates by modelsViewModel.states.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val whisperState = modelStates.firstOrNull {
        it.selected && it.model.role == ModelRole.TRANSCRIPTION
    } ?: modelStates.firstOrNull { it.model.id == "whisper-tiny" }
    val selectedNote = notes.firstOrNull { it.id == state.selectedNoteId }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.toggleRecording()
        } else {
            viewModel.onMicroPermissionDenied()
        }
    }

    LaunchedEffect(state.selectedNoteId) {
        confirmDelete = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            MinotHeader(
                kicker = "TON COMPAGNON LOCAL",
                title = "Minot",
                subtitle = "Tes idées, tes notes, ton IA. Rien ne quitte ton téléphone.",
                trailing = {
                    TextButton(onClick = onCheckUpdate) {
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )
        }
        state.message?.let { message ->
            item {
                MinotMessage(
                    message = message,
                    onDismiss = viewModel::dismissMessage,
                    isError = state.messageIsError,
                )
            }
        }
        if (selectedNote != null) {
            item {
                NoteDetail(
                    note = selectedNote,
                    state = state,
                    whisperState = whisperState,
                    onBack = { viewModel.selectNote(null) },
                    onPlay = { viewModel.play(selectedNote) },
                    onTranscribe = { viewModel.transcribe(selectedNote) },
                    onDelete = { confirmDelete = true },
                    onDownloadModel = { modelsViewModel.download(it) },
                    onCancelModel = { modelsViewModel.cancel(it) },
                    onOpenModels = onOpenModels,
                )
            }
        } else {
            item {
                RecordingCard(
                    state = state,
                    onRecord = {
                        if (state.isRecording || ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            viewModel.toggleRecording()
                        } else {
                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                )
            }
            if (state.isBusy) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Rechercher une note, un mot-clé…") },
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_search),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
            }
            item {
                MinotSectionHeading(
                    title = if (state.query.isBlank()) "Tes notes" else "Résultats",
                    trailing = {
                        MinotPill(
                            "${notes.size}",
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
            if (notes.isEmpty()) {
                item {
                    EmptyNotes(query = state.query)
                }
            } else {
                items(notes, key = { it.id }) { note ->
                    NoteCard(note = note, onClick = { viewModel.selectNote(note.id) })
                }
            }
        }
    }

    if (confirmDelete && selectedNote != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer cette note ?") },
            text = { Text("L’enregistrement audio et sa transcription seront supprimés de ton téléphone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(selectedNote)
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

@Composable
private fun RecordingCard(
    state: NotesUiState,
    onRecord: () -> Unit,
) {
    MinotCard(
        containerColor = MinotPalette.Ink,
        contentColor = MinotPalette.Cream,
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MinotPixelMark(Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "CAPTURE LOCALE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MinotPalette.Yellow,
                )
            }
            Text(
                if (state.isRecording) "J’écoute…" else "Parle. Minot garde tout ici.",
                style = MaterialTheme.typography.headlineSmall,
                color = MinotPalette.Cream,
            )
            Text(
                if (state.isRecording) {
                    "Termine quand tu as fini, la note sera enregistrée automatiquement."
                } else {
                    "Une idée, une réunion, une pensée : enregistre-la en un geste."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MinotPalette.Cream.copy(alpha = 0.72f),
            )
            Button(
                onClick = onRecord,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MinotPalette.DeepOrange,
                    contentColor = MinotPalette.Ink,
                ),
            ) {
                Icon(
                    painterResource(if (state.isRecording) R.drawable.ic_stop else R.drawable.ic_mic),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(9.dp))
                Text(if (state.isRecording) "Arrêter et enregistrer" else "Enregistrer une note")
            }
            if (state.isRecording) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = MinotPalette.Yellow,
                    trackColor = MinotPalette.Cream.copy(alpha = 0.18f),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_shield),
                    contentDescription = null,
                    tint = MinotPalette.Apricot,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "Audio et transcription restent dans le stockage privé",
                    style = MaterialTheme.typography.bodySmall,
                    color = MinotPalette.Cream.copy(alpha = 0.72f),
                )
            }
        }
    }
}

@Composable
private fun NoteCard(
    note: NoteEntity,
    onClick: () -> Unit,
) {
    MinotCard(modifier = Modifier.clickable(onClick = onClick)) {
        Column(
            modifier = Modifier.padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(note.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        formatDate(note.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                note.transcript.ifBlank { "Pas encore transcrite" },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                MinotPill(
                    formatDuration(note.durationSeconds),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (note.transcript.isBlank()) {
                    MinotPill(
                        "À TRANSCRIRE",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyNotes(query: String) {
    MinotCard {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MinotPixelMark(Modifier.size(38.dp))
            Text(
                if (query.isBlank()) "Ta première note commence ici" else "Aucun résultat",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (query.isBlank()) {
                    "Appuie sur le micro et laisse Minot garder tes idées pour toi."
                } else {
                    "Essaie un autre mot-clé ou efface la recherche."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoteDetail(
    note: NoteEntity,
    state: NotesUiState,
    whisperState: ModelUiState?,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onTranscribe: () -> Unit,
    onDelete: () -> Unit,
    onDownloadModel: (fr.minot.ai.AiModel) -> Unit,
    onCancelModel: (fr.minot.ai.AiModel) -> Unit,
    onOpenModels: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = null,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text("Toutes les notes")
        }
        Text(note.title, style = MaterialTheme.typography.headlineSmall)
        Text(
            "${formatDate(note.createdAt)} · ${formatDuration(note.durationSeconds)} · ${note.theme}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MinotCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconButton(
                    onClick = onPlay,
                    modifier = Modifier
                        .size(46.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                ) {
                    Icon(
                        painterResource(
                            if (state.playingNoteId == note.id) R.drawable.ic_pause else R.drawable.ic_play,
                        ),
                        contentDescription = if (state.playingNoteId == note.id) "Arrêter" else "Écouter",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Note vocale", style = MaterialTheme.typography.titleSmall)
                    Text(
                        formatDuration(note.durationSeconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                TextButton(
                    onClick = onTranscribe,
                    enabled = state.busyNoteId == null && whisperState?.downloaded == true,
                ) {
                    Text(if (state.busyNoteId == note.id) "Transcription…" else "Transcrire")
                }
            }
        }
        if (state.busyNoteId == note.id) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (whisperState == null || !whisperState.downloaded) {
            MinotCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Modèle de transcription", style = MaterialTheme.typography.titleSmall)
                    Text(
                        whisperState?.model?.name ?: "Choisis un modèle Whisper dans le catalogue",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (whisperState != null) {
                        ModelDownloadControls(
                            state = whisperState,
                            onDownload = { onDownloadModel(whisperState.model) },
                            onCancel = { onCancelModel(whisperState.model) },
                        )
                    }
                    TextButton(onClick = onOpenModels) { Text("Voir tous les modèles") }
                }
            }
        }
        MinotCard {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "TRANSCRIPTION LOCALE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    note.transcript.ifBlank { "La transcription apparaîtra ici après analyse sur l’appareil." },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        TextButton(
            onClick = onDelete,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                painterResource(R.drawable.ic_trash),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text("Supprimer la note", color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun formatDate(timestamp: Long): String =
    SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.FRANCE).format(Date(timestamp))

private fun formatDuration(seconds: Long): String =
    String.format(Locale.FRANCE, "%d:%02d", seconds / 60, seconds % 60)
