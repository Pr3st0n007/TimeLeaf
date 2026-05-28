package com.timeleaf.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 → v2: introduces the local `notifications` table populated by
 * [com.timeleaf.data.repository.NotificationRepository].
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS notifications (
                id TEXT NOT NULL PRIMARY KEY,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                payloadJson TEXT NOT NULL,
                readAt INTEGER,
                createdAt INTEGER NOT NULL,
                eventId TEXT,
                calendarId TEXT,
                isDirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_createdAt ON notifications(createdAt)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_notifications_readAt ON notifications(readAt)")
    }
}

val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
