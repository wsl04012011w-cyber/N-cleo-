package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AssistantPresetEntity::class,
        ModelSlotEntity::class,
        ConversationEntity::class,
        MessageEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class NucleoDatabase : RoomDatabase() {
    abstract fun assistantPresetDao(): AssistantPresetDao
    abstract fun modelSlotDao(): ModelSlotDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile
        private var INSTANCE: NucleoDatabase? = null

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE model_slots ADD COLUMN mmprojUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE model_slots ADD COLUMN mmprojFilePath TEXT")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN agentActionsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): NucleoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NucleoDatabase::class.java,
                    "nucleo_chat.db"
                ).addMigrations(MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
