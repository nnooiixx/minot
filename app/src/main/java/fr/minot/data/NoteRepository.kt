package fr.minot.data

import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NoteRepository(
    private val dao: NoteDao,
    filesDir: File,
) {
    private val recordingsDir = File(filesDir, "recordings").canonicalFile

    val notes: Flow<List<NoteEntity>> = dao.observeNotes()

    suspend fun create(audioFile: File, createdAt: Long, durationSeconds: Long): Long {
        val date = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.FRANCE).format(Date(createdAt))
        return dao.insert(
            NoteEntity(
                title = "Note du $date",
                audioPath = audioFile.absolutePath,
                createdAt = createdAt,
                durationSeconds = durationSeconds,
            ),
        )
    }

    suspend fun update(note: NoteEntity) = dao.update(note)

    suspend fun delete(note: NoteEntity) {
        dao.delete(note)
        val audioFile = File(note.audioPath).canonicalFile
        if (audioFile.parentFile == recordingsDir) {
            audioFile.delete()
        }
    }
}
