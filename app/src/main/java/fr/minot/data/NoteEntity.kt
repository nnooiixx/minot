package fr.minot.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val audioPath: String,
    val transcript: String = "",
    val theme: String = "Général",
    val createdAt: Long,
    val durationSeconds: Long,
)
