package fr.minot.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.minot.data.NoteEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotesScreen(viewModel: NotesViewModel = viewModel()) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.toggleRecording()
        } else {
            viewModel.onMicroPermissionDenied()
        }
    }
    val selectedNote = notes.firstOrNull { it.id == state.selectedNoteId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Minot", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Ton IA de poche. Tout reste sur ton téléphone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = {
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
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.isRecording) "Arrêter et enregistrer" else "Enregistrer une note")
        }
        if (state.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        state.message?.let { message ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(message, modifier = Modifier.weight(1f).padding(12.dp))
                    TextButton(onClick = viewModel::dismissMessage) { Text("Fermer") }
                }
            }
        }

        if (selectedNote != null) {
            NoteDetail(
                note = selectedNote,
                state = state,
                onBack = { viewModel.selectNote(null) },
                onPlay = { viewModel.play(selectedNote) },
                onTranscribe = { viewModel.transcribe(selectedNote) },
                onDelete = { viewModel.delete(selectedNote) },
            )
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    viewModel.setQuery(it)
                },
                label = { Text("Rechercher dans les notes") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            if (notes.isEmpty()) {
                Text(
                    if (query.isBlank()) "Aucune note pour le moment" else "Aucun résultat",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(notes, key = { it.id }) { note ->
                        NoteCard(note = note, onClick = { viewModel.selectNote(note.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteCard(note: NoteEntity, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(note.title, style = MaterialTheme.typography.titleMedium)
            Text(
                "${formatDate(note.createdAt)} · ${formatDuration(note.durationSeconds)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                note.transcript.ifBlank { "Pas encore transcrite" },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun NoteDetail(
    note: NoteEntity,
    state: NotesUiState,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onTranscribe: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Retour") }
        Text(note.title, style = MaterialTheme.typography.headlineSmall)
        Text(
            "${formatDate(note.createdAt)} · ${formatDuration(note.durationSeconds)} · ${note.theme}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPlay) {
                Text(if (state.playingNoteId == note.id) "Arrêter" else "Écouter")
            }
            Button(
                onClick = onTranscribe,
                enabled = state.busyNoteId == null,
            ) {
                Text(if (state.busyNoteId == note.id) "Transcription…" else "Transcrire")
            }
        }
        if (state.busyNoteId == note.id) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Text(
                note.transcript.ifBlank { "La transcription apparaîtra ici après analyse locale." },
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Button(
            onClick = onDelete,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
            Text("Supprimer la note")
        }
    }
}

private fun formatDate(timestamp: Long): String =
    SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.FRANCE).format(Date(timestamp))

private fun formatDuration(seconds: Long): String =
    String.format(Locale.FRANCE, "%d:%02d", seconds / 60, seconds % 60)
