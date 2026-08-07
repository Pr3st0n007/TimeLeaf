import fs from 'fs';
import path from 'path';
import postgres from 'postgres';
import { config } from '../config.js';

let _sql: ReturnType<typeof postgres> | null = null;
let _schemaEnsured = false;

function buildSqlClient() {
  return postgres(config.DATABASE_URL, {
    max: 10,
    idle_timeout: 30,
    connect_timeout: 10,
    ssl: 'prefer',
  });
}

export function getDb(): ReturnType<typeof postgres> {
  if (!_sql) {
    _sql = buildSqlClient();
  }
  return _sql;
}

async function waitForDatabase(): Promise<void> {
  const maxAttempts = 15;
  for (let attempt = 1; attempt <= maxAttempts; attempt += 1) {
    try {
      const sql = buildSqlClient();
      await sql`SELECT 1`;
      await sql.end();
      return;
    } catch (error) {
      if (attempt === maxAttempts) {
        throw error;
      }
      await new Promise((resolve) => setTimeout(resolve, 1000));
    }
  }
}

async function applyInitSql(sql: ReturnType<typeof postgres>): Promise<void> {
  const initSqlPath = path.resolve(process.cwd(), 'infrastructure', 'postgres', 'init.sql');
  if (!fs.existsSync(initSqlPath)) {
    return;
  }

  const fileContents = fs.readFileSync(initSqlPath, 'utf8');
  const statements = fileContents
    .split(/;\s*\n/)
    .map((statement) => statement.trim())
    .filter(Boolean)
    .filter((statement) => !statement.startsWith('--'));

  for (const statement of statements) {
    const query = statement.endsWith(';') ? statement : `${statement};`;
    await sql.unsafe(query);
  }
}

export async function ensureSchemaCompatibility(): Promise<void> {
  await waitForDatabase();
  if (_schemaEnsured) {
    return;
  }

  const sql = getDb();
  await applyInitSql(sql);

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
