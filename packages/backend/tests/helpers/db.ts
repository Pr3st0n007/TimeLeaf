import postgres from 'postgres';
import fs from 'node:fs';
import path from 'node:path';

let testSql: ReturnType<typeof postgres> | null = null;
let schemaBootstrapped = false;

function resolveMigrationsDir(): string {
  return path.resolve(process.cwd(), 'src', 'db', 'migrations');
}

function extractUpSql(fileContents: string): string {
  const downMarker = fileContents.search(/^\s*--\s*down:/im);
  return downMarker >= 0 ? fileContents.slice(0, downMarker) : fileContents;
}

export async function bootstrapTestDbSchema(): Promise<void> {
  if (schemaBootstrapped) {
    return;
  }

  const sql = getTestDb();
  const migrationsDir = resolveMigrationsDir();
  const files = fs
    .readdirSync(migrationsDir)
    .filter((file) => file.endsWith('.sql'))
    .sort((a, b) => a.localeCompare(b));

  for (const file of files) {
    const fullPath = path.join(migrationsDir, file);
    const upSql = extractUpSql(fs.readFileSync(fullPath, 'utf8')).trim();
    if (!upSql) {
      continue;
    }
    await sql.unsafe(upSql);
  }

  await sql`
    INSERT INTO app_settings (id)
    VALUES (1)
    ON CONFLICT (id) DO NOTHING
  `;

  schemaBootstrapped = true;
}

export function getTestDb(): ReturnType<typeof postgres> {
  if (!testSql) {
    const url = process.env['DATABASE_URL'] ?? 'postgres://timeleaf:timeleaf_dev@localhost:5435/timeleaf_test';
    testSql = postgres(url, { max: 5, onnotice: () => undefined });
  }
  return testSql;
}

export async function cleanupTestDb(): Promise<void> {
  const sql = getTestDb();
  await bootstrapTestDbSchema();
  await sql`TRUNCATE TABLE refresh_tokens, push_devices, notifications, tasks, memos, event_attachments, event_reactions, event_comments, event_attendees, event_reminders, event_reminder_deliveries, events, task_subtasks, task_comments, calendar_members, calendars, users CASCADE`;
  await sql`
    INSERT INTO app_settings (id, allow_self_registration, setup_completed_at, setup_completed_by)
    VALUES (1, FALSE, NULL, NULL)
    ON CONFLICT (id) DO UPDATE
    SET
      allow_self_registration = EXCLUDED.allow_self_registration,
      setup_completed_at = EXCLUDED.setup_completed_at,
      setup_completed_by = EXCLUDED.setup_completed_by,
      updated_at = now()
  `;
}

export async function closeTestDb(): Promise<void> {
  if (testSql) {
    await testSql.end();
    testSql = null;
    schemaBootstrapped = false;
  }
}
