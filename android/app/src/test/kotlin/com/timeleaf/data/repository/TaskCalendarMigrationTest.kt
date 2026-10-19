package com.timeleaf.data.repository

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.db.Converters
import com.timeleaf.data.db.MIGRATION_10_11
import com.timeleaf.data.db.MIGRATION_11_12
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class TaskCalendarMigrationTest {
    @Test
    fun `migration drops tasks without calendars and preserves assigned task data`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext<Context>(),
        ).callback(object : SupportSQLiteOpenHelper.Callback(10) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }

            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE tasks (
                        id TEXT NOT NULL PRIMARY KEY, calendarId TEXT, createdBy TEXT NOT NULL,
                        assignedTo TEXT, assigneeIds TEXT NOT NULL, title TEXT NOT NULL, description TEXT,
                        priority TEXT NOT NULL, dueDate TEXT, status TEXT NOT NULL, version INTEGER NOT NULL,
                        syncedAt INTEGER, isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, recurrenceRule TEXT,
                        recurrenceUntil INTEGER, parentTaskId TEXT, reminderOffsets TEXT NOT NULL,
                        pendingScope TEXT NOT NULL, pendingOccurrenceDueDate TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE task_subtasks (
                        id TEXT NOT NULL PRIMARY KEY, taskId TEXT NOT NULL, createdBy TEXT NOT NULL,
                        title TEXT NOT NULL, isDone INTEGER NOT NULL, position INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, isDirty INTEGER NOT NULL,
                        isDeleted INTEGER NOT NULL, syncedAt INTEGER,
                        FOREIGN KEY(taskId) REFERENCES tasks(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_task_subtasks_taskId ON task_subtasks(taskId)")
                db.execSQL(
                    """
                    INSERT INTO tasks (
                        id, calendarId, createdBy, assigneeIds, title, priority, status, version,
                        isDirty, isDeleted, createdAt, updatedAt, reminderOffsets, pendingScope
                    ) VALUES
                        ('unassigned', NULL, 'creator-1', '[]', 'Legacy unassigned', 'medium', 'open', 1, 0, 0, 1, 1, '', 'this'),
                        ('assigned', 'calendar-1', 'creator-1', '[]', 'Assigned task', 'high', 'open', 3, 1, 0, 2, 3, '15', 'all')
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO task_subtasks (
                        id, taskId, createdBy, title, isDone, position, createdAt, updatedAt, isDirty, isDeleted
                    ) VALUES ('child', 'assigned', 'creator-1', 'Keep me', 0, 0, 1, 1, 0, 0)
                    """.trimIndent(),
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val database = helper.writableDatabase
            MIGRATION_10_11.migrate(database)

            database.query("SELECT id, calendarId, version, isDirty, reminderOffsets, personAssigneeIds FROM tasks").use { cursor ->
                org.junit.Assert.assertTrue(cursor.moveToFirst())
                assertEquals("assigned", cursor.getString(0))
                assertEquals("calendar-1", cursor.getString(1))
                assertEquals(3, cursor.getInt(2))
                assertEquals(1, cursor.getInt(3))
                assertEquals("15", cursor.getString(4))
                assertEquals("[]", cursor.getString(5))
                assertFalse(cursor.moveToNext())
            }
            database.query("SELECT title FROM task_subtasks WHERE id = 'child'").use { cursor ->
                org.junit.Assert.assertTrue(cursor.moveToFirst())
                assertEquals("Keep me", cursor.getString(0))
            }
            database.query("PRAGMA table_info(tasks)").use { cursor ->
                var calendarRequired = false
                while (cursor.moveToNext()) {
                    if (cursor.getString(1) == "calendarId") calendarRequired = cursor.getInt(3) == 1
                }
                org.junit.Assert.assertTrue(calendarRequired)
            }
            database.query("PRAGMA foreign_key_check").use { cursor ->
                val hasViolation = cursor.moveToFirst()
                assertFalse(
                    if (hasViolation) "${cursor.getString(0)} row ${cursor.getString(1)} references ${cursor.getString(2)}"
                    else "",
                    hasViolation,
                )
            }
        } finally {
            helper.close()
        }
    }

    @Test
    fun `migration merges assignee ids into one person keyed list`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext<Context>(),
        ).callback(object : SupportSQLiteOpenHelper.Callback(11) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }

            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE tasks (
                        id TEXT NOT NULL PRIMARY KEY, calendarId TEXT NOT NULL, createdBy TEXT NOT NULL,
                        assignedTo TEXT, assigneeIds TEXT NOT NULL, personAssigneeIds TEXT NOT NULL,
                        title TEXT NOT NULL, description TEXT, priority TEXT NOT NULL, dueDate TEXT,
                        status TEXT NOT NULL, version INTEGER NOT NULL, syncedAt INTEGER,
                        isDirty INTEGER NOT NULL, isDeleted INTEGER NOT NULL, createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL, recurrenceRule TEXT, recurrenceUntil INTEGER,
                        parentTaskId TEXT, reminderOffsets TEXT NOT NULL, pendingScope TEXT NOT NULL,
                        pendingOccurrenceDueDate TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE task_subtasks (
                        id TEXT NOT NULL PRIMARY KEY, taskId TEXT NOT NULL, createdBy TEXT NOT NULL,
                        title TEXT NOT NULL, isDone INTEGER NOT NULL, position INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, isDirty INTEGER NOT NULL,
                        isDeleted INTEGER NOT NULL, syncedAt INTEGER,
                        FOREIGN KEY(taskId) REFERENCES tasks(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX index_task_subtasks_taskId ON task_subtasks(taskId)")
                db.execSQL(
                    """
                    INSERT INTO tasks (
                        id, calendarId, createdBy, assigneeIds, personAssigneeIds, title, priority,
                        status, version, isDirty, isDeleted, createdAt, updatedAt, reminderOffsets, pendingScope
                    ) VALUES ('task-1', 'calendar-1', 'creator', '["login-person"]',
                        '["managed-person","login-person"]', 'Keep task', 'medium', 'open',
                        1, 0, 0, 1, 1, '', 'this')
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO task_subtasks (
                        id, taskId, createdBy, title, isDone, position, createdAt, updatedAt, isDirty, isDeleted
                    ) VALUES ('child-1', 'task-1', 'creator', 'Keep subtask', 0, 0, 1, 1, 0, 0)
                    """.trimIndent(),
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        try {
            val database = helper.writableDatabase
            MIGRATION_11_12.migrate(database)

            database.query("SELECT assigneeIds FROM tasks WHERE id = 'task-1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(listOf("login-person", "managed-person"), Converters().toStringList(cursor.getString(0)))
            }
            database.query("PRAGMA table_info(tasks)").use { cursor ->
                val columns = mutableSetOf<String>()
                while (cursor.moveToNext()) columns += cursor.getString(1)
                assertTrue("assigneeIds" in columns)
                assertFalse("personAssigneeIds" in columns)
            }
            database.query("SELECT title FROM task_subtasks WHERE id = 'child-1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Keep subtask", cursor.getString(0))
            }
            database.query("PRAGMA foreign_key_check").use { cursor ->
                val hasViolation = cursor.moveToFirst()
                assertFalse(
                    if (hasViolation) "${cursor.getString(0)} row ${cursor.getString(1)} references ${cursor.getString(2)}"
                    else "",
                    hasViolation,
                )
            }
        } finally {
            helper.close()
        }
    }
}