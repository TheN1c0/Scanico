package com.bravobytes.scanico.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

// Nunca usar fallbackToDestructiveMigration: cada cambio de versión lleva su migración.
@Database(entities = [DocumentEntity::class], version = 1, exportSchema = true)
abstract class ScanicoDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
}
