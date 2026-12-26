package fr.minot.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.MinotApplication
import fr.minot.ai.WhisperNative
import fr.minot.audio.WavHeader
import fr.minot.core.MinotCore
import fr.minot.data.NoteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class NotesUiState(
    val isRecording: Boolean = false,
    val isBusy: Boolean = false,
    val busyNoteId: Long? = null,
    val playingNoteId: Long? = null,
    val selectedNoteId: Long? = null,
    val message: String? = null,
)

class NotesViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val repository = app.noteRepository
    private val recorder = app.wavRecorder
    private val player = app.audioPlayer
    private val modelManager = app.modelManager
    private val query = MutableStateFlow("")
    private val mutableUiState = MutableStateFlow(NotesUiState())

    val uiState = mutableUiState.asStateFlow()

    val notes = combine(repository.notes, query) { notes, currentQuery ->
        if (currentQuery.isBlank()) {
            notes
        } else {
            withContext(Dispatchers.Default) {
                notes.map { note ->
                    note to MinotCore.searchScore(
                        currentQuery,
                        "${note.title}\n${note.transcript}\n${note.theme}",
                    )
                }.filter { it.second > 0.0 }
                    .sortedByDescending { it.second }
                    .map { it.first }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setQuery(value: String) {
        query.value = value
    }

    fun selectNote(id: Long?) {
        mutableUiState.update { it.copy(selectedNoteId = id) }
    }

    fun toggleRecording() {
        if (mutableUiState.value.isRecording) {
            stopRecording()
        } else {
            startRecording()
        }
    }

    fun play(note: NoteEntity) {
        if (mutableUiState.value.playingNoteId == note.id) {
            player.stop()
            mutableUiState.update { it.copy(playingNoteId = null) }
            return
        }
        try {
            player.play(File(note.audioPath)) {
                mutableUiState.update { state ->
                    if (state.playingNoteId == note.id) state.copy(playingNoteId = null) else state
                }
            }
            mutableUiState.update { it.copy(playingNoteId = note.id, message = null) }
        } catch (error: Exception) {
            mutableUiState.update { it.copy(message = error.message ?: "Lecture impossible") }
        }
    }

    fun transcribe(note: NoteEntity) {
        val model = modelManager.whisper
        if (!modelManager.isDownloaded(model)) {
            mutableUiState.update {
                it.copy(message = "Téléchargez Whisper Tiny dans l’onglet Modèles")
            }
            return
        }
        viewModelScope.launch {
            mutableUiState.update { it.copy(busyNoteId = note.id, message = null) }
            try {
                val transcript = withContext(Dispatchers.IO) {
                    WhisperNative.transcribe(
                        modelManager.file(model).absolutePath,
                        note.audioPath,
                        "auto",
                    )
                }.trim()
                if (transcript.isEmpty()) {
                    throw IllegalStateException("Aucune parole détectée")
                }
                val title = withContext(Dispatchers.Default) { MinotCore.buildTitle(transcript) }
                repository.update(note.copy(title = title, transcript = transcript))
            } catch (error: Exception) {
                mutableUiState.update {
                    it.copy(message = error.message ?: "Transcription impossible")
                }
            } finally {
                mutableUiState.update { it.copy(busyNoteId = null) }
            }
        }
    }

    fun delete(note: NoteEntity) {
        viewModelScope.launch {
            if (mutableUiState.value.playingNoteId == note.id) {
                player.stop()
            }
            withContext(Dispatchers.IO) { repository.delete(note) }
            mutableUiState.update {
                it.copy(selectedNoteId = null, playingNoteId = null, message = null)
            }
        }
    }

    fun dismissMessage() {
        mutableUiState.update { it.copy(message = null) }
    }

    fun onMicroPermissionDenied() {
        mutableUiState.update {
            it.copy(message = "Autorisez le micro dans les réglages Android pour enregistrer une note")
        }
    }

    private fun startRecording() {
        val permission = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO)
        if (permission != PackageManager.PERMISSION_GRANTED) {
            mutableUiState.update { it.copy(message = "L’autorisation du micro est requise") }
            return
        }
        viewModelScope.launch {
            mutableUiState.update { it.copy(isBusy = true, message = null) }
            try {
                val file = File(app.filesDir, "recordings/note_${System.currentTimeMillis()}.wav")
                withContext(Dispatchers.IO) { recorder.start(file) }
                mutableUiState.update { it.copy(isRecording = true, isBusy = false) }
            } catch (error: Exception) {
                mutableUiState.update {
                    it.copy(isBusy = false, message = error.message ?: "Enregistrement impossible")
                }
            }
        }
    }

    private fun stopRecording() {
        viewModelScope.launch {
            mutableUiState.update { it.copy(isBusy = true, message = null) }
            try {
                val file = withContext(Dispatchers.IO) { recorder.stop() }
                val createdAt = System.currentTimeMillis()
                repository.create(file, createdAt, WavHeader.durationSeconds(file))
                mutableUiState.update {
                    it.copy(isRecording = false, isBusy = false, message = "Note enregistrée")
                }
            } catch (error: Exception) {
                mutableUiState.update {
                    it.copy(
                        isRecording = false,
                        isBusy = false,
                        message = error.message ?: "Enregistrement impossible",
                    )
                }
            }
        }
    }

    override fun onCleared() {
        if (mutableUiState.value.isRecording) {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
        }
        player.stop()
    }
}
