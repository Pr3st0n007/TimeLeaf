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

/**
 * v2 → v3: adds the additional event-editor columns introduced by T-B1
 * (url, label colour, recurrence-until cache, reminder offset list and the
 * pending edit scope used by [com.timeleaf.data.sync.MutationQueue]).
 * All new columns are nullable / have safe defaults so existing rows stay
 * readable without backfill.
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN url TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN labelColor TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN recurrenceUntil INTEGER")
        db.execSQL("ALTER TABLE events ADD COLUMN reminderOffsets TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE events ADD COLUMN pendingScope TEXT NOT NULL DEFAULT 'this'")
    }
}

/**
 * v3 -> v4: recurring parity columns.
 * - parentEventId stores override->master linkage (`parent_event_id` from API)
 * - pendingOccurrenceStart stores `occurrence_start` for queued scoped mutations
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN parentEventId TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN pendingOccurrenceStart INTEGER")
    }
}

/**
 * v4 -> v5: pinned events (T-E1). Column defaults to 0 (false) so existing
 * rows stay readable without backfill.
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v5 → v6: task recurrence, reminders, and subtasks.
 *  - Adds recurrence/reminder columns to `tasks` (all nullable/defaulted).
 *  - Creates the `task_subtasks` checklist table.
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // Extend tasks table
        db.execSQL("ALTER TABLE tasks ADD COLUMN recurrenceRule TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN recurrenceUntil INTEGER")
        db.execSQL("ALTER TABLE tasks ADD COLUMN parentTaskId TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN reminderOffsets TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE tasks ADD COLUMN pendingScope TEXT NOT NULL DEFAULT 'this'")
        db.execSQL("ALTER TABLE tasks ADD COLUMN pendingOccurrenceDueDate TEXT")

        // Subtasks (checklist items)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS task_subtasks (
                id TEXT NOT NULL PRIMARY KEY,
                taskId TEXT NOT NULL,
                createdBy TEXT NOT NULL,
                title TEXT NOT NULL,
                isDone INTEGER NOT NULL DEFAULT 0,
                position INTEGER NOT NULL DEFAULT 0,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                isDirty INTEGER NOT NULL DEFAULT 0,
                isDeleted INTEGER NOT NULL DEFAULT 0,
                syncedAt INTEGER,
                FOREIGN KEY(taskId) REFERENCES tasks(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_task_subtasks_taskId ON task_subtasks(taskId)")
    }
}

val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN participantIds TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE events ADD COLUMN participantsVisible INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_8_9: Migration = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE events_new (
                id TEXT NOT NULL PRIMARY KEY,
                calendarId TEXT NOT NULL,
                createdBy TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT,
                startAt INTEGER NOT NULL,
                endAt INTEGER NOT NULL,
                allDay INTEGER NOT NULL,
                location TEXT,
                url TEXT,
                labelColor TEXT,
                recurrenceRule TEXT,
                recurrenceUntil INTEGER,
                parentEventId TEXT,
                reminderOffsets TEXT NOT NULL,
                pinned INTEGER NOT NULL,
                status TEXT NOT NULL,
                version INTEGER NOT NULL,
                syncedAt INTEGER,
                isDirty INTEGER NOT NULL,
                isDeleted INTEGER NOT NULL,
                pendingScope TEXT NOT NULL,
                pendingOccurrenceStart INTEGER,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                canEdit INTEGER NOT NULL,
                visibility TEXT NOT NULL,
                participantIds TEXT NOT NULL DEFAULT '[]'
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO events_new (
                id, calendarId, createdBy, title, description, startAt, endAt, allDay, location, url,
                labelColor, recurrenceRule, recurrenceUntil, parentEventId, reminderOffsets, pinned, status,
                version, syncedAt, isDirty, isDeleted, pendingScope, pendingOccurrenceStart, createdAt,
                updatedAt, canEdit, visibility, participantIds
            )
            SELECT
                id, calendarId, createdBy, title, description, startAt, endAt, allDay, location, url,
                labelColor, recurrenceRule, recurrenceUntil, parentEventId, reminderOffsets, pinned, status,
                version, syncedAt, isDirty, isDeleted, pendingScope, pendingOccurrenceStart, createdAt,
                updatedAt, canEdit, visibility, participantIds
            FROM events
            """.trimIndent()
        )
        db.execSQL("DROP TABLE events")
        db.execSQL("ALTER TABLE events_new RENAME TO events")
    }
}

val MIGRATION_9_10: Migration = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN assigneeIds TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("UPDATE tasks SET assigneeIds = '[\"' || assignedTo || '\"]' WHERE assignedTo IS NOT NULL")
    }
}

val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DELETE FROM tasks WHERE calendarId IS NULL")
        db.execSQL(
            """
            CREATE TABLE tasks_new (
                id TEXT NOT NULL,
                calendarId TEXT NOT NULL,
                createdBy TEXT NOT NULL,
                assignedTo TEXT,
                assigneeIds TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT,
                priority TEXT NOT NULL,
                dueDate TEXT,
                status TEXT NOT NULL,
                version INTEGER NOT NULL,
                syncedAt INTEGER,
                isDirty INTEGER NOT NULL,
                isDeleted INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                recurrenceRule TEXT,
                recurrenceUntil INTEGER,
                parentTaskId TEXT,
                reminderOffsets TEXT NOT NULL,
                pendingScope TEXT NOT NULL,
                pendingOccurrenceDueDate TEXT,
                personAssigneeIds TEXT NOT NULL DEFAULT '[]',
                PRIMARY KEY(id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO tasks_new (
                id, calendarId, createdBy, assignedTo, assigneeIds, title, description,
                priority, dueDate, status, version, syncedAt, isDirty, isDeleted,
                createdAt, updatedAt, recurrenceRule, recurrenceUntil, parentTaskId,
                reminderOffsets, pendingScope, pendingOccurrenceDueDate, personAssigneeIds
            )
            SELECT
                id, calendarId, createdBy, assignedTo, assigneeIds, title, description,
                priority, dueDate, status, version, syncedAt, isDirty, isDeleted,
                createdAt, updatedAt, recurrenceRule, recurrenceUntil, parentTaskId,
                reminderOffsets, pendingScope, pendingOccurrenceDueDate, '[]'
            FROM tasks
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE task_subtasks_new (
                id TEXT NOT NULL,
                taskId TEXT NOT NULL,
                createdBy TEXT NOT NULL,
                title TEXT NOT NULL,
                isDone INTEGER NOT NULL,
                position INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                isDirty INTEGER NOT NULL,
                isDeleted INTEGER NOT NULL,
                syncedAt INTEGER,
                PRIMARY KEY(id),
                FOREIGN KEY(taskId) REFERENCES tasks_new(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO task_subtasks_new (
                id, taskId, createdBy, title, isDone, position, createdAt, updatedAt, isDirty, isDeleted, syncedAt
            )
            SELECT id, taskId, createdBy, title, isDone, position, createdAt, updatedAt, isDirty, isDeleted, syncedAt
            FROM task_subtasks
            """.trimIndent()
        )
        db.execSQL("DROP TABLE task_subtasks")
        db.execSQL("DROP TABLE tasks")
        db.execSQL("ALTER TABLE tasks_new RENAME TO tasks")
        db.execSQL("ALTER TABLE task_subtasks_new RENAME TO task_subtasks")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_task_subtasks_taskId ON task_subtasks(taskId)")
    }
}

val MIGRATION_11_12: Migration = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val converters = Converters()
        db.query("SELECT id, assigneeIds, personAssigneeIds FROM tasks").use { cursor ->
            while (cursor.moveToNext()) {
                val assignees = linkedSetOf<String>()
                assignees += converters.toStringList(cursor.getString(1))
                assignees += converters.toStringList(cursor.getString(2))
                db.execSQL(
                    "UPDATE tasks SET assigneeIds = ? WHERE id = ?",
                    arrayOf(converters.fromStringList(assignees.toList()), cursor.getString(0)),
                )
            }
        }
        db.execSQL(
            """
            CREATE TABLE tasks_new (
                id TEXT NOT NULL,
                calendarId TEXT NOT NULL,
                createdBy TEXT NOT NULL,
                assignedTo TEXT,
                assigneeIds TEXT NOT NULL,
                title TEXT NOT NULL,
                description TEXT,
                priority TEXT NOT NULL,
                dueDate TEXT,
                status TEXT NOT NULL,
                version INTEGER NOT NULL,
                syncedAt INTEGER,
                isDirty INTEGER NOT NULL,
                isDeleted INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                recurrenceRule TEXT,
                recurrenceUntil INTEGER,
                parentTaskId TEXT,
                reminderOffsets TEXT NOT NULL,
                pendingScope TEXT NOT NULL,
                pendingOccurrenceDueDate TEXT,
                PRIMARY KEY(id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO tasks_new (
                id, calendarId, createdBy, assignedTo, assigneeIds, title, description,
                priority, dueDate, status, version, syncedAt, isDirty, isDeleted,
                createdAt, updatedAt, recurrenceRule, recurrenceUntil, parentTaskId,
                reminderOffsets, pendingScope, pendingOccurrenceDueDate
            )
            SELECT
                id, calendarId, createdBy, assignedTo, assigneeIds, title, description,
                priority, dueDate, status, version, syncedAt, isDirty, isDeleted,
                createdAt, updatedAt, recurrenceRule, recurrenceUntil, parentTaskId,
                reminderOffsets, pendingScope, pendingOccurrenceDueDate
            FROM tasks
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE task_subtasks_new (
                id TEXT NOT NULL,
                taskId TEXT NOT NULL,
                createdBy TEXT NOT NULL,
                title TEXT NOT NULL,
                isDone INTEGER NOT NULL,
                position INTEGER NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                isDirty INTEGER NOT NULL,
                isDeleted INTEGER NOT NULL,
                syncedAt INTEGER,
                PRIMARY KEY(id),
                FOREIGN KEY(taskId) REFERENCES tasks_new(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO task_subtasks_new (
                id, taskId, createdBy, title, isDone, position, createdAt, updatedAt, isDirty, isDeleted, syncedAt
            )
            SELECT id, taskId, createdBy, title, isDone, position, createdAt, updatedAt, isDirty, isDeleted, syncedAt
            FROM task_subtasks
            """.trimIndent()
        )
        db.execSQL("DROP TABLE task_subtasks")
        db.execSQL("DROP TABLE tasks")
        db.execSQL("ALTER TABLE tasks_new RENAME TO tasks")
        db.execSQL("ALTER TABLE task_subtasks_new RENAME TO task_subtasks")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_task_subtasks_taskId ON task_subtasks(taskId)")
    }
}

val MIGRATION_12_13: Migration = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN attendeeGroupId TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN assigneeGroupId TEXT")
    }
}

val MIGRATION_13_14: Migration = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN recurrenceSeriesId TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN occurrenceDueDate TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN seriesOrderDate TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN pendingTaskChanges TEXT")
        db.execSQL("ALTER TABLE tasks ADD COLUMN recurrenceExceptions TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE events ADD COLUMN optionalParticipantIds TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("UPDATE events SET optionalParticipantIds = participantIds")
    }
}

val ALL_MIGRATIONS: Array<Migration> = arrayOf(
    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_7_8, MIGRATION_8_9,
    MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14,
)
