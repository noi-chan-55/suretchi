package io.github.surechigai.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [MessageEntity::class, AckEntity::class, BlockedAuthorEntity::class, SettingsEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messages(): MessageDao
    abstract fun acks(): AckDao
    abstract fun blocks(): BlockDao
    abstract fun settings(): SettingsDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "surechigai.db")
                // Future schema changes must ship explicit migrations; received posts are user data.
                .build()
    }
}
