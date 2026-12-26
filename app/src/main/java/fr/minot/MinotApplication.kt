package fr.minot

import android.app.Application
import fr.minot.ai.ModelManager
import fr.minot.audio.NoteAudioPlayer
import fr.minot.audio.WavRecorder
import fr.minot.data.MinotDatabase
import fr.minot.data.NoteRepository

class MinotApplication : Application() {
    val database by lazy { MinotDatabase.create(this) }
    val noteRepository by lazy { NoteRepository(database.noteDao(), filesDir) }
    val modelManager by lazy { ModelManager(this) }
    val wavRecorder = WavRecorder(this)
    val audioPlayer = NoteAudioPlayer()
}
