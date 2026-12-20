package dev.jin.coder.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.RoomDatabase

@Database(
    entities = [
        SessionEntity::class,
        MessageEntity::class,
        DiffRecordEntity::class,
        SnapshotEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class OpenCodeDatabase : RoomDatabase() {
    abstract fun agentDao(): AgentDao

    companion object {
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `messages` ADD COLUMN `reasoningSummary` TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: OpenCodeDatabase? = null

        fun getInstance(context: Context): OpenCodeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OpenCodeDatabase::class.java,
                    "opencode_android.db"
                ).addMigrations(MIGRATION_4_5)
                    .fallbackToDestructiveMigration(true)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
