import { afterAll, beforeEach, describe, expect, it } from '@jest/globals';
import fs from 'node:fs';
import path from 'node:path';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';

const MIGRATION_PATH = 'src/db/migrations/20261207_00_issue_271_event_reminder_rules.sql';

afterAll(async () => {
  await closeTestDb();
});

beforeEach(cleanupTestDb);

async function applyMigration(): Promise<void> {
  const migration = fs.readFileSync(path.resolve(process.cwd(), MIGRATION_PATH), 'utf8');
  await getTestDb().unsafe(migration.split('-- down:')[0].replace('-- up:', ''));
}

describe('event reminder migration', () => {
  it('promotes the creator rule, preserves differing recipient rules, rounds legacy values, and is repeatable', async () => {
    const sql = getTestDb();
    const creator = await createTestUser({ username: 'reminder_migration_creator' });
    const recipient = await createTestUser({ username: 'reminder_migration_recipient' });
    const unsubscribed = await createTestUser({ username: 'reminder_migration_unsubscribed' });
    const [calendar] = await sql<{ id: string }[]>`
      SELECT default_event_calendar_id AS id FROM users WHERE id = ${creator.id}
    `;
    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendar.id}, ${creator.id}, 'Legacy reminder', '2026-04-10T09:00:00Z', '2026-04-10T10:00:00Z')
      RETURNING id
    `;

    await sql`INSERT INTO calendar_reminder_settings (calendar_id, days_before, time_of_day, repeat_minutes)
      VALUES (${calendar.id}, 3, '08:30', 60)`;
    await sql`INSERT INTO calendar_reminder_subscriptions (calendar_id, user_id, enabled, timezone)
      VALUES (${calendar.id}, ${creator.id}, TRUE, 'Europe/Berlin'),
        (${calendar.id}, ${recipient.id}, TRUE, 'UTC'),
        (${calendar.id}, ${unsubscribed.id}, FALSE, 'UTC')`;
    await sql`INSERT INTO event_reminders (event_id, user_id, offset_min)
      VALUES (${event.id}, ${creator.id}, 5),
        (${event.id}, ${creator.id}, 15),
        (${event.id}, ${unsubscribed.id}, 60)`;

    await applyMigration();

    const [shared] = await sql<{
      mode: string;
      reminder_offsets: number[];
      time_of_day: string;
      repeat_minutes: number | null;
    }[]>`SELECT mode, reminder_offsets, time_of_day, repeat_minutes
      FROM event_reminder_defaults WHERE event_id = ${event.id}`;
    expect(shared).toMatchObject({
      mode: 'custom',
      reminder_offsets: [5, 15],
      time_of_day: '08:30',
      repeat_minutes: null,
    });

    const overrides = await sql<{
      user_id: string;
      mode: string;
      reminder_offsets: number[];
      repeat_minutes: number | null;
    }[]>`SELECT user_id, mode, reminder_offsets, repeat_minutes
      FROM event_reminder_overrides WHERE event_id = ${event.id} ORDER BY user_id`;
    expect(overrides).toHaveLength(2);
    expect(overrides.find((rule) => rule.user_id === recipient.id)).toMatchObject({
      mode: 'custom',
      reminder_offsets: [1440],
      repeat_minutes: 60,
    });
    expect(overrides.find((rule) => rule.user_id === unsubscribed.id)).toMatchObject({
      mode: 'custom',
      reminder_offsets: [60],
      repeat_minutes: null,
    });

    const [subscription] = await sql<{ enabled: boolean }[]>`
      SELECT enabled FROM calendar_reminder_subscriptions
      WHERE calendar_id = ${calendar.id} AND user_id = ${unsubscribed.id}`;
    expect(subscription.enabled).toBe(false);

    await applyMigration();
    expect(await sql`SELECT event_id FROM event_reminder_defaults WHERE event_id = ${event.id}`).toHaveLength(1);
    expect(await sql`SELECT user_id FROM event_reminder_overrides WHERE event_id = ${event.id}`).toHaveLength(2);
  });
});
