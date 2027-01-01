package com.example.va.memory

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        TaskEntity::class,
        ExecutionHistoryEntity::class,
        UserPreferenceEntity::class,
        SkillEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class VaDatabase : RoomDatabase() {
    abstract fun conversations(): ConversationDao
    abstract fun tasks(): TaskDao
    abstract fun history(): ExecutionHistoryDao
    abstract fun preferences(): UserPreferenceDao
    abstract fun skills(): SkillDao

    companion object {
        fun create(context: Context): VaDatabase {
            return Room.databaseBuilder(context.applicationContext, VaDatabase::class.java, "va-memory.db")
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
