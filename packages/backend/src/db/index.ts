import fs from 'fs';
import path from 'path';
import postgres from 'postgres';
import { config } from '../config.js';

let _sql: ReturnType<typeof postgres> | null = null;
let _schemaEnsured = false;

function resolveInitSqlPath(startDir: string): string | undefined {
  let currentDir = path.resolve(startDir);

  while (true) {
    const candidate = path.join(currentDir, 'infrastructure', 'postgres', 'init.sql');
    if (fs.existsSync(candidate)) {
      return candidate;
    }

    const parentDir = path.dirname(currentDir);
    if (parentDir === currentDir) {
      return undefined;
    }

    currentDir = parentDir;
  }
}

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
  const initSqlPath = resolveInitSqlPath(process.cwd());
  if (!initSqlPath || !fs.existsSync(initSqlPath)) {
    return;
  }

  const fileContents = fs.readFileSync(initSqlPath, 'utf8');
  // Remove line comments so comment-prefixed statements are still executed.
  const normalizedSql = fileContents.replace(/^\s*--.*$/gm, '');
  const statements = normalizedSql
    .split(/;\s*\n/)
    .map((statement) => statement.trim())
    .filter(Boolean)
    .filter((statement) => !statement.startsWith('--'));

  for (const statement of statements) {
    const query = statement.endsWith(';') ? statement : `${statement};`;
    await sql.unsafe(query);
  }
}

async function assertBaseSchema(sql: ReturnType<typeof postgres>): Promise<void> {
  const rows = await sql<{ regclass: string | null }[]>`
    SELECT to_regclass('public.users') AS regclass
  `;

  if (!rows[0]?.regclass) {
    throw new Error('Schema initialization did not create public.users. Check DATABASE_URL and infrastructure/postgres/init.sql.');
  }
}

export async function ensureSchemaCompatibility(): Promise<void> {
  await waitForDatabase();
  if (_schemaEnsured) {
    return;
  }

  const sql = getDb();
  await applyInitSql(sql);
  await assertBaseSchema(sql);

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
