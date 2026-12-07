import postgres from 'postgres';
import fs from 'node:fs';
import path from 'node:path';

let testSql: ReturnType<typeof postgres> | null = null;
let schemaBootstrapped = false;

function resolveMigrationsDir(): string {
  return path.resolve(process.cwd(), '../../infrastructure/postgres/init.sql');
}

export async function bootstrapTestDbSchema(): Promise<void> {
  if (schemaBootstrapped) {
    return;
  }

  const sql = getTestDb();
  await sql.unsafe(fs.readFileSync(resolveMigrationsDir(), 'utf8'));
  const eventReminderMigration = fs.readFileSync(
    path.resolve(process.cwd(), 'src/db/migrations/20261207_00_issue_271_event_reminder_rules.sql'),
    'utf8',
  );
  await sql.unsafe(eventReminderMigration.split('-- down:')[0].replace('-- up:', ''));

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
  for (let attempt = 1; ; attempt += 1) {
    try {
      await sql`TRUNCATE TABLE refresh_tokens, push_devices, notifications, tasks, memos, event_attachments, event_reactions, event_comments, event_attendees, event_reminders, event_reminder_deliveries, events, calendar_members, calendars, users CASCADE`;
      break;
    } catch (error) {
      if ((error as { code?: string }).code !== '40P01' || attempt >= 3) throw error;
      await new Promise((resolve) => setTimeout(resolve, attempt * 100));
    }
  }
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
