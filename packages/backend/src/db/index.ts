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
  await sql`ALTER TABLE events ADD COLUMN IF NOT EXISTS label_color VARCHAR(16)`;
  await sql`ALTER TABLE events ADD COLUMN IF NOT EXISTS url TEXT`;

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
