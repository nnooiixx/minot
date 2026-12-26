package fr.minot.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [NoteEntity::class], version = 1, exportSchema = false)
abstract class MinotDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        fun create(context: Context): MinotDatabase =
            Room.databaseBuilder(context, MinotDatabase::class.java, "minot.db").build()
    }
}
