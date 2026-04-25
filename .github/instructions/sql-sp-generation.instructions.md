---
description: 'Guidelines for generating SQL statements, stored procedures, and database migration scripts. Covers naming conventions, data types, query patterns, transaction handling, and parameterization.'
applyTo: '**/*.sql'
---
# SQL Statement and Stored Procedure Generation Guidelines

## Naming Conventions

| Object | Convention | Example |
|--------|------------|---------|
| Tables | `snake_case`, singular | `user`, `calendar_event` |
| Columns | `snake_case` | `created_at`, `user_id` |
| Primary key | Always `id` | `id BIGSERIAL PRIMARY KEY` |
| Foreign keys | `<table_singular>_id` | `user_id`, `event_id` |
| Indexes | `idx_<table>_<columns>` | `idx_user_email` |
| Unique constraints | `uq_<table>_<columns>` | `uq_user_email` |
| Check constraints | `chk_<table>_<rule>` | `chk_event_end_after_start` |
| Stored procedures | `usp_` prefix, PascalCase | `usp_CreateEvent` |
| Functions | `fn_` prefix, PascalCase | `fn_GetUserEvents` |
| Parameters | `@camelCase` (SQL Server) / `p_camelCase` (PostgreSQL) | `@userId`, `p_userId` |

## Table Structure Standards

Every table must have these standard columns:

```sql
CREATE TABLE calendar_event (
  id           BIGSERIAL PRIMARY KEY,
  -- ... domain columns ...
  created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
  deleted_at   TIMESTAMPTZ,          -- NULL = active (soft delete)
  version      INTEGER NOT NULL DEFAULT 1  -- optimistic locking
);
```

## SQL Keyword Formatting

- **Uppercase all SQL keywords**: `SELECT`, `FROM`, `WHERE`, `JOIN`, `ON`, `AND`, `ORDER BY`, `GROUP BY`, `HAVING`, `INSERT INTO`, `UPDATE`, `DELETE FROM`, `CREATE TABLE`, `ALTER TABLE`, etc.
- Indent column lists and conditions consistently (2 or 4 spaces).
- Align `ON` clause with `JOIN`.

```sql
-- GOOD
SELECT
  u.id,
  u.email,
  u.full_name,
  COUNT(e.id) AS event_count
FROM "user" u
  LEFT JOIN calendar_event e ON e.user_id = u.id AND e.deleted_at IS NULL
WHERE u.deleted_at IS NULL
  AND u.created_at >= $1
GROUP BY u.id, u.email, u.full_name
ORDER BY event_count DESC;

-- BAD
select * from user join calendar_event on user.id = calendar_event.user_id;
```

## Column Selection

**Never use `SELECT *`** in production queries:

```sql
-- BAD
SELECT * FROM "user" WHERE id = $1;

-- GOOD
SELECT id, email, full_name, created_at FROM "user" WHERE id = $1;
```

## Parameterization — No Dynamic SQL

**Always use parameterized queries**. Never concatenate user input into SQL strings.

```sql
-- PostgreSQL: numbered placeholders
SELECT id, email FROM "user" WHERE email = $1 AND deleted_at IS NULL;

-- SQL Server: named parameters
SELECT id, email FROM [user] WHERE email = @email AND deleted_at IS NULL;
```

## Stored Procedure Template (PostgreSQL)

```sql
CREATE OR REPLACE FUNCTION usp_CreateCalendarEvent(
  p_userId      BIGINT,
  p_title       VARCHAR(255),
  p_startAt     TIMESTAMPTZ,
  p_endAt       TIMESTAMPTZ,
  p_description TEXT DEFAULT NULL
)
RETURNS BIGINT
LANGUAGE plpgsql
AS $$
DECLARE
  v_eventId BIGINT;
BEGIN
  -- Validate end is after start
  IF p_endAt <= p_startAt THEN
    RAISE EXCEPTION 'End time must be after start time';
  END IF;

  INSERT INTO calendar_event (user_id, title, start_at, end_at, description)
  VALUES (p_userId, p_title, p_startAt, p_endAt, p_description)
  RETURNING id INTO v_eventId;

  RETURN v_eventId;
END;
$$;
```

## Transaction Handling

Use explicit transactions for multi-statement operations:

```sql
BEGIN;

  UPDATE "user"
  SET email = $1, updated_at = NOW()
  WHERE id = $2 AND deleted_at IS NULL;

  INSERT INTO audit_log (user_id, action, table_name, record_id, changed_at)
  VALUES ($2, 'UPDATE_EMAIL', 'user', $2, NOW());

COMMIT;
```

Always pair `BEGIN` with `COMMIT` or `ROLLBACK`. Handle errors with `EXCEPTION` blocks in PL/pgSQL.

## Soft Deletes

Use `deleted_at` timestamp for soft deletes — never physically `DELETE` rows in domain tables:

```sql
-- Soft delete
UPDATE calendar_event
SET deleted_at = NOW(), updated_at = NOW()
WHERE id = $1 AND user_id = $2 AND deleted_at IS NULL;

-- Always filter in queries
SELECT id, title, start_at
FROM calendar_event
WHERE user_id = $1 AND deleted_at IS NULL;
```

## Optimistic Locking

Use `version` column to detect concurrent modifications:

```sql
UPDATE calendar_event
SET
  title      = $1,
  updated_at = NOW(),
  version    = version + 1
WHERE id = $2
  AND version = $3    -- expected version from client
  AND deleted_at IS NULL;

-- Check affected rows = 1; if 0, raise concurrency conflict
```

## Index Guidelines

```sql
-- Single column for frequent equality lookups
CREATE INDEX idx_calendar_event_user_id ON calendar_event (user_id);

-- Partial index — exclude deleted rows (smaller, faster)
CREATE INDEX idx_calendar_event_active_start
  ON calendar_event (user_id, start_at)
  WHERE deleted_at IS NULL;

-- GIN index for JSONB/array columns
CREATE INDEX idx_event_metadata ON calendar_event USING GIN (metadata);
```

## Migration File Standards

- Name migrations: `V<timestamp>__<description>.sql` (Flyway) or sequential numbers
- One schema change per migration
- Always include both `up` and rollback considerations
- Test migrations against a copy of production data before applying

```sql
-- V20260425120000__add_recurring_events.sql
ALTER TABLE calendar_event
  ADD COLUMN recurrence_rule TEXT,
  ADD COLUMN recurrence_end_at TIMESTAMPTZ;

COMMENT ON COLUMN calendar_event.recurrence_rule IS 'RRULE string per RFC 5545';
```
