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

  // 004_simplify_timezones: store everything in UTC; timezone is a display concern.
  await sql`ALTER TABLE IF EXISTS users ADD COLUMN IF NOT EXISTS use_browser_timezone BOOLEAN NOT NULL DEFAULT FALSE`;
  await sql`ALTER TABLE IF EXISTS events DROP COLUMN IF EXISTS timezone`;
  await sql`ALTER TABLE IF EXISTS calendars DROP COLUMN IF EXISTS timezone`;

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
