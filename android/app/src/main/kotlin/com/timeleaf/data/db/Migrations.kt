package com.timeleaf.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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

val MIGRATION_14_15: Migration = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN filterPersonIds TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE events ADD COLUMN recurrenceExceptions TEXT NOT NULL DEFAULT '[]'")
    }
}

val MIGRATION_15_16: Migration = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE calendars ADD COLUMN personalUserId TEXT")
        db.execSQL("ALTER TABLE calendars ADD COLUMN defaultEventDurationMinutes INTEGER")
        db.execSQL("ALTER TABLE calendars ADD COLUMN defaultEventStartHour INTEGER")
        db.execSQL("ALTER TABLE calendars ADD COLUMN defaultEventAssignment TEXT")
        db.execSQL("ALTER TABLE calendars ADD COLUMN defaultTaskAssignment TEXT")
        db.execSQL("ALTER TABLE calendars ADD COLUMN groupId TEXT")
        db.execSQL("ALTER TABLE calendars ADD COLUMN defaultVisibility TEXT")
        db.execSQL("ALTER TABLE calendars ADD COLUMN role TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN attendeesLoaded INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """
            CREATE TABLE calendar_invitees (
                calendarId TEXT NOT NULL,
                id TEXT NOT NULL,
                userId TEXT,
                displayName TEXT NOT NULL,
                canManage INTEGER NOT NULL,
                canRelease INTEGER NOT NULL,
                PRIMARY KEY(calendarId, id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_calendar_invitees_calendarId ON calendar_invitees(calendarId)")
    }
}

val MIGRATION_16_17: Migration = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN attendeeSyncPending INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_17_18: Migration = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN permissionBlocked INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_18_19: Migration = object : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE notifications ADD COLUMN ownerUserId TEXT")
        db.execSQL("ALTER TABLE notifications ADD COLUMN targetType TEXT")
        db.execSQL("ALTER TABLE notifications ADD COLUMN targetId TEXT")
        db.execSQL("ALTER TABLE notifications ADD COLUMN inviteId TEXT")
        db.execSQL("ALTER TABLE notifications ADD COLUMN occurrenceStart TEXT")
        db.execSQL("CREATE INDEX index_notifications_ownerUserId ON notifications(ownerUserId)")
    }
}

val MIGRATION_19_20: Migration = object : Migration(19, 20) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN recurrenceSeriesId TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN occurrenceStart INTEGER")
        db.execSQL("ALTER TABLE events ADD COLUMN seriesVersion INTEGER")
        db.execSQL("ALTER TABLE events ADD COLUMN pendingEventBaseValues TEXT")
    }
}

val MIGRATION_20_21: Migration = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE offline_cache_snapshots (
                ownerUserId TEXT NOT NULL,
                cacheKey TEXT NOT NULL,
                loadedAt INTEGER NOT NULL,
                PRIMARY KEY(ownerUserId, cacheKey)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE cached_people (
                ownerUserId TEXT NOT NULL,
                id TEXT NOT NULL,
                userId TEXT,
                displayName TEXT NOT NULL,
                canManage INTEGER NOT NULL,
                canRelease INTEGER NOT NULL,
                PRIMARY KEY(ownerUserId, id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE cached_groups (
                ownerUserId TEXT NOT NULL,
                id TEXT NOT NULL,
                name TEXT NOT NULL,
                role TEXT NOT NULL,
                acceptedAt TEXT,
                PRIMARY KEY(ownerUserId, id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE cached_group_members (
                ownerUserId TEXT NOT NULL,
                groupId TEXT NOT NULL,
                id TEXT NOT NULL,
                personId TEXT NOT NULL,
                displayName TEXT NOT NULL,
                role TEXT NOT NULL,
                calendarRole TEXT NOT NULL,
                acceptedAt TEXT,
                PRIMARY KEY(ownerUserId, groupId, id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cached_group_members_ownerUserId_groupId ON cached_group_members(ownerUserId, groupId)")
        db.execSQL(
            """
            CREATE TABLE cached_person_shares (
                ownerUserId TEXT NOT NULL,
                personId TEXT NOT NULL,
                recipientId TEXT NOT NULL,
                visibility TEXT NOT NULL,
                PRIMARY KEY(ownerUserId, personId, recipientId)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cached_person_shares_ownerUserId_personId ON cached_person_shares(ownerUserId, personId)")
        db.execSQL(
            """
            CREATE TABLE cached_person_managers (
                ownerUserId TEXT NOT NULL,
                personId TEXT NOT NULL,
                managerId TEXT NOT NULL,
                displayName TEXT NOT NULL,
                canRevoke INTEGER NOT NULL,
                PRIMARY KEY(ownerUserId, personId, managerId)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cached_person_managers_ownerUserId_personId ON cached_person_managers(ownerUserId, personId)")
        db.execSQL(
            """
            CREATE TABLE cached_event_attendees (
                ownerUserId TEXT NOT NULL,
                eventId TEXT NOT NULL,
                attendeeId TEXT NOT NULL,
                userId TEXT NOT NULL,
                responseStatus TEXT,
                displayName TEXT,
                isOptional INTEGER NOT NULL,
                PRIMARY KEY(ownerUserId, eventId, userId)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cached_event_attendees_ownerUserId_eventId ON cached_event_attendees(ownerUserId, eventId)")
        db.execSQL(
            """
            CREATE TABLE cached_event_permissions (
                ownerUserId TEXT NOT NULL,
                eventId TEXT NOT NULL,
                personId TEXT NOT NULL,
                visibility TEXT,
                canEdit INTEGER,
                PRIMARY KEY(ownerUserId, eventId, personId)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cached_event_permissions_ownerUserId_eventId ON cached_event_permissions(ownerUserId, eventId)")
        db.execSQL(
            """
            CREATE TABLE pending_attendee_mutations (
                ownerUserId TEXT NOT NULL,
                eventId TEXT NOT NULL,
                baseAttendeesJson TEXT NOT NULL,
                expectedAttendeesJson TEXT NOT NULL,
                desiredAttendeesJson TEXT NOT NULL,
                queuedAt INTEGER NOT NULL,
                attemptCount INTEGER NOT NULL DEFAULT 0,
                lastErrorCode TEXT,
                lastErrorMessage TEXT,
                PRIMARY KEY(ownerUserId, eventId)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_pending_attendee_mutations_queuedAt ON pending_attendee_mutations(queuedAt)")
        db.execSQL("CREATE INDEX index_pending_attendee_mutations_ownerUserId_eventId ON pending_attendee_mutations(ownerUserId, eventId)")
    }
}

val MIGRATION_21_22: Migration = object : Migration(21, 22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE events ADD COLUMN eventReminderDefault TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN personalReminderOverride TEXT")
        db.execSQL("ALTER TABLE events ADD COLUMN effectiveReminder TEXT")
    }
}

/** Indices for the calendar range query, per-calendar lookups and due-date queries. */
val MIGRATION_22_23: Migration = object : Migration(22, 23) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS index_events_startAt ON events(startAt)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_events_calendarId ON events(calendarId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_tasks_calendarId ON tasks(calendarId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_tasks_dueDate ON tasks(dueDate)")
    }
}
