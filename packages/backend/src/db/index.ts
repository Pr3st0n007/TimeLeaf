import postgres from 'postgres';
import { config } from '../config.js';

let _sql: ReturnType<typeof postgres> | null = null;
let _schemaEnsured = false;

export function getDb(): ReturnType<typeof postgres> {
  if (!_sql) {
    _sql = postgres(config.DATABASE_URL, {
      max: 10,
      idle_timeout: 30,
      connect_timeout: 10,
    });
  }
  return _sql;
}

export async function ensureSchemaCompatibility(): Promise<void> {
  if (_schemaEnsured) {
    return;
  }

  const sql = getDb();

  // Keep startup resilient for existing volumes created from older schemas.
  await sql`ALTER TABLE IF EXISTS events ADD COLUMN IF NOT EXISTS label_color VARCHAR(16)`;
  await sql`ALTER TABLE IF EXISTS events ADD COLUMN IF NOT EXISTS url TEXT`;
  // Per-occurrence exclusions (EXDATEs) for a recurring master event.
  await sql`ALTER TABLE IF EXISTS events ADD COLUMN IF NOT EXISTS recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}'`;

  // 004_simplify_timezones: store everything in UTC; timezone is a display concern.
  await sql`ALTER TABLE IF EXISTS users ADD COLUMN IF NOT EXISTS use_browser_timezone BOOLEAN NOT NULL DEFAULT FALSE`;
  await sql`ALTER TABLE IF EXISTS events DROP COLUMN IF EXISTS timezone`;
  await sql`ALTER TABLE IF EXISTS calendars DROP COLUMN IF EXISTS timezone`;

  // 005_user_format_prefs: per-user date/time format and week-start preferences.
  await sql`ALTER TABLE IF EXISTS users ADD COLUMN IF NOT EXISTS date_format VARCHAR(16) NOT NULL DEFAULT 'auto'`;
  await sql`ALTER TABLE IF EXISTS users ADD COLUMN IF NOT EXISTS time_format VARCHAR(8)  NOT NULL DEFAULT 'auto'`;
  await sql`ALTER TABLE IF EXISTS users ADD COLUMN IF NOT EXISTS week_start  SMALLINT    NOT NULL DEFAULT 1`;
  await sql`ALTER TABLE IF EXISTS users DROP CONSTRAINT IF EXISTS users_date_format_check`;
  await sql`ALTER TABLE IF EXISTS users DROP CONSTRAINT IF EXISTS users_time_format_check`;
  await sql`ALTER TABLE IF EXISTS users DROP CONSTRAINT IF EXISTS users_week_start_check`;
  await sql`ALTER TABLE IF EXISTS users ADD CONSTRAINT users_date_format_check
    CHECK (date_format IN ('auto','iso','eu_dot','eu_slash','us_slash','long'))`;
  await sql`ALTER TABLE IF EXISTS users ADD CONSTRAINT users_time_format_check
    CHECK (time_format IN ('auto','h24','h12'))`;
  // 006_user_week_start_saturday: allow Saturday (6) as week start.
  await sql`ALTER TABLE IF EXISTS users DROP CONSTRAINT IF EXISTS users_week_start_check`;
  await sql`ALTER TABLE IF EXISTS users ADD CONSTRAINT users_week_start_check
    CHECK (week_start IN (0, 1, 6))`;

  await sql`
    CREATE TABLE IF NOT EXISTS event_attachments (
      id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      event_id         UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
      uploaded_by      UUID NOT NULL REFERENCES users(id),
      original_name    VARCHAR(255) NOT NULL,
      stored_name      VARCHAR(255) NOT NULL UNIQUE,
      mime_type        VARCHAR(120) NOT NULL,
      size_bytes       BIGINT NOT NULL CHECK (size_bytes > 0),
      storage_path     TEXT NOT NULL,
      checksum_sha256  CHAR(64),
      created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
      deleted_at       TIMESTAMPTZ
    )
  `;
  await sql`
    CREATE INDEX IF NOT EXISTS idx_event_attachments_event_id
      ON event_attachments(event_id)
      WHERE deleted_at IS NULL
  `;
  await sql`
    CREATE INDEX IF NOT EXISTS idx_event_attachments_uploaded_by
      ON event_attachments(uploaded_by)
      WHERE deleted_at IS NULL
  `;

  // 007_push_devices: per-device push registrations (UnifiedPush / ntfy).
  await sql`
    CREATE TABLE IF NOT EXISTS push_devices (
      id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      endpoint      TEXT NOT NULL,
      instance_id   TEXT NOT NULL UNIQUE,
      created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
      last_seen_at  TIMESTAMPTZ NOT NULL DEFAULT now()
    )
  `;
  await sql`CREATE INDEX IF NOT EXISTS idx_push_devices_user_id ON push_devices(user_id)`;

  // 008_event_comments: chat-style comments on events.
  await sql`
    CREATE TABLE IF NOT EXISTS event_comments (
      id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
      event_id    UUID        NOT NULL REFERENCES events(id) ON DELETE CASCADE,
      author_id   UUID        NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
      body        TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
      created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
      updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
      deleted_at  TIMESTAMPTZ
    )
  `;
  await sql`CREATE INDEX IF NOT EXISTS idx_event_comments_event_created ON event_comments(event_id, created_at DESC)`;

  // 009_event_reactions: emoji reactions on events.
  await sql`
    CREATE TABLE IF NOT EXISTS event_reactions (
      event_id   UUID        NOT NULL REFERENCES events(id) ON DELETE CASCADE,
      user_id    UUID        NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
      emoji      TEXT        NOT NULL CHECK (length(emoji) BETWEEN 1 AND 16),
      created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
      PRIMARY KEY (event_id, user_id, emoji)
    )
  `;
  await sql`CREATE INDEX IF NOT EXISTS idx_event_reactions_event_id ON event_reactions(event_id)`;

  // 010_memos: Keep/Memos — unscheduled notes attached to a calendar.
  await sql`
    CREATE TABLE IF NOT EXISTS memos (
      id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
      calendar_id  UUID        NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
      author_id    UUID        NOT NULL REFERENCES users(id),
      body         TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 2000),
      created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
      updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
      deleted_at   TIMESTAMPTZ
    )
  `;
  await sql`CREATE INDEX IF NOT EXISTS idx_memos_calendar_deleted ON memos(calendar_id, deleted_at)`;

  // 011_event_pinned: pinned flag for events (TimeTree-style "sort/pin").
  await sql`ALTER TABLE IF EXISTS events ADD COLUMN IF NOT EXISTS pinned BOOLEAN NOT NULL DEFAULT FALSE`;

  // 012_recurrence_and_reminder_delivery: retained for deployments that predate migrations.
  await sql`ALTER TABLE IF EXISTS tasks ADD COLUMN IF NOT EXISTS recurrence_rule TEXT`;
  await sql`ALTER TABLE IF EXISTS tasks ADD COLUMN IF NOT EXISTS recurrence_until TIMESTAMPTZ`;
  await sql`ALTER TABLE IF EXISTS tasks ADD COLUMN IF NOT EXISTS recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}'`;
  await sql`ALTER TABLE IF EXISTS tasks ADD COLUMN IF NOT EXISTS parent_task_id UUID REFERENCES tasks(id) ON DELETE SET NULL`;
  await sql`ALTER TABLE IF EXISTS tasks ADD COLUMN IF NOT EXISTS reminder_offsets INTEGER[] NOT NULL DEFAULT '{}'`;
  await sql`CREATE INDEX IF NOT EXISTS idx_tasks_parent_task_id ON tasks(parent_task_id)`;
  await sql`CREATE INDEX IF NOT EXISTS idx_tasks_recurrence ON tasks(recurrence_rule) WHERE recurrence_rule IS NOT NULL`;
  await sql`ALTER TABLE IF EXISTS notifications ADD COLUMN IF NOT EXISTS delivery_claimed_at TIMESTAMPTZ`;
  await sql`ALTER TABLE IF EXISTS notifications ADD COLUMN IF NOT EXISTS delivery_attempts INTEGER NOT NULL DEFAULT 0`;
  await sql`CREATE INDEX IF NOT EXISTS idx_notifications_due_unclaimed ON notifications(trigger_at, delivery_claimed_at) WHERE sent_at IS NULL`;
  await sql`
    CREATE TABLE IF NOT EXISTS event_reminder_deliveries (
      id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
      event_reminder_id   UUID NOT NULL REFERENCES event_reminders(id) ON DELETE CASCADE,
      occurrence_start    TIMESTAMPTZ NOT NULL,
      notification_id     UUID REFERENCES notifications(id) ON DELETE SET NULL,
      delivery_claimed_at TIMESTAMPTZ,
      delivery_attempts   INTEGER NOT NULL DEFAULT 0,
      sent_at             TIMESTAMPTZ,
      created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
      updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
      UNIQUE (event_reminder_id, occurrence_start)
    )
  `;
  await sql`CREATE INDEX IF NOT EXISTS idx_event_reminder_deliveries_due ON event_reminder_deliveries(sent_at, delivery_claimed_at) WHERE sent_at IS NULL`;

  _schemaEnsured = true;
}

export async function closeDb(): Promise<void> {
  if (_sql) {
    await _sql.end();
    _sql = null;
    _schemaEnsured = false;
  }
}

export { postgres };
