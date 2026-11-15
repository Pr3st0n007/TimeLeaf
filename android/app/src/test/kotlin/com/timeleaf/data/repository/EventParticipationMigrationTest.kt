package com.timeleaf.data.repository

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.db.Converters
import com.timeleaf.data.db.MIGRATION_7_8
import com.timeleaf.data.db.MIGRATION_8_9
import com.timeleaf.data.db.MIGRATION_14_15
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class EventParticipationMigrationTest {
    @Test
    fun `filter person ids migration preserves existing events with an empty default`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(ApplicationProvider.getApplicationContext())
            .callback(object : SupportSQLiteOpenHelper.Callback(14) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE events (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL)")
                    db.execSQL("INSERT INTO events (id, title) VALUES ('cached', 'Cached event')")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        helper.use { databaseHelper ->
            val database = databaseHelper.writableDatabase
            MIGRATION_14_15.migrate(database)
            database.query("SELECT title, filterPersonIds, recurrenceExceptions FROM events WHERE id = 'cached'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Cached event", cursor.getString(0))
                assertEquals("[]", cursor.getString(1))
                assertEquals("[]", cursor.getString(2))
            }
        }
    }

    @Test
    fun `participation columns preserve existing drafts and use empty safe defaults`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(ApplicationProvider.getApplicationContext())
            .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE events (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL)")
                    db.execSQL("INSERT INTO events (id, title) VALUES ('draft', 'Unsynced draft')")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        helper.use { databaseHelper ->
            val database = databaseHelper.writableDatabase
            MIGRATION_7_8.migrate(database)
            database.query("SELECT title, participantIds, participantsVisible FROM events WHERE id = 'draft'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Unsynced draft", cursor.getString(0))
                assertEquals("[]", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
            }
            val converters = Converters()
            assertEquals(listOf("first", "second"), converters.toStringList(converters.fromStringList(listOf("first", "second"))))
        }
    }

    @Test
    fun `removing roster visibility preserves local events and participant ids`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(ApplicationProvider.getApplicationContext())
            .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE events (
                            id TEXT NOT NULL PRIMARY KEY, calendarId TEXT NOT NULL, createdBy TEXT NOT NULL,
                            title TEXT NOT NULL, description TEXT, startAt INTEGER NOT NULL, endAt INTEGER NOT NULL,
                            allDay INTEGER NOT NULL, location TEXT, url TEXT, labelColor TEXT, recurrenceRule TEXT,
                            recurrenceUntil INTEGER, parentEventId TEXT, reminderOffsets TEXT NOT NULL,
                            pinned INTEGER NOT NULL, status TEXT NOT NULL, version INTEGER NOT NULL, syncedAt INTEGER,
                            isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL, pendingScope TEXT NOT NULL,
                            pendingOccurrenceStart INTEGER, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                            canEdit INTEGER NOT NULL, visibility TEXT NOT NULL,
                            participantIds TEXT NOT NULL DEFAULT '[]', participantsVisible INTEGER NOT NULL DEFAULT 0
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO events (
                            id, calendarId, createdBy, title, startAt, endAt, allDay, reminderOffsets, pinned,
                            status, version, isDirty, isDeleted, pendingScope, createdAt, updatedAt, canEdit,
                            visibility, participantIds, participantsVisible
                        ) VALUES ('draft', 'calendar', '', 'Offline draft', 1, 2, 0, '', 0,
                            'confirmed', 1, 1, 0, 'this', 1, 1, 1, 'full', '["person"]', 1)
                        """.trimIndent()
                    )
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        helper.use { databaseHelper ->
            val database = databaseHelper.writableDatabase
            MIGRATION_8_9.migrate(database)
            database.query("SELECT title, participantIds FROM events WHERE id = 'draft'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Offline draft", cursor.getString(0))
                assertEquals("[\"person\"]", cursor.getString(1))
            }
            database.query("PRAGMA table_info(events)").use { cursor ->
                val columns = mutableSetOf<String>()
                while (cursor.moveToNext()) columns += cursor.getString(1)
                assertFalse("participantsVisible" in columns)
            }
        }
    }
}