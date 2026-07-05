import postgres from 'postgres';

let testSql: ReturnType<typeof postgres> | null = null;

export function getTestDb(): ReturnType<typeof postgres> {
  if (!testSql) {
    const url = process.env['DATABASE_URL'] ?? 'postgres://postgres:postgres@localhost:5432/timeleaf_test';
    testSql = postgres(url, { max: 5 });
  }
  return testSql;
}

export async function cleanupTestDb(): Promise<void> {
  if (testSql) {
    await testSql`TRUNCATE TABLE refresh_tokens, push_devices, notifications, tasks, memos, event_attachments, event_comments, event_attendees, event_reminders, events, calendar_members, calendars, users CASCADE`;
  }
}

export async function closeTestDb(): Promise<void> {
  if (testSql) {
    await testSql.end();
    testSql = null;
  }
}
