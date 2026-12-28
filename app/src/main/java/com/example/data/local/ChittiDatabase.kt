package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ChatMessageEntity::class, FactEntity::class, ReminderEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ChittiDatabase : RoomDatabase() {
    abstract fun chittiDao(): ChittiDao

    companion object {
        @Volatile
        private var INSTANCE: ChittiDatabase? = null

        fun getInstance(context: Context): ChittiDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    ChittiDatabase::class.java,
                    "chitti_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
