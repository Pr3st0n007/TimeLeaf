import { getTestDb } from './db.js';
import crypto from 'crypto';
import argon2 from 'argon2';

export interface TestUser {
  id: string;
  username: string;
  email: string;
  password: string;
  display_name: string;
}

export async function createTestUser(overrides: Partial<TestUser> = {}): Promise<TestUser> {
  const sql = getTestDb();
  const password = overrides.password ?? 'TestPassword123!';
  const password_hash = await argon2.hash(password, { type: argon2.argon2id, memoryCost: 65536, timeCost: 3 });
  const username = overrides.username ?? `test_${crypto.randomUUID().slice(0, 8)}`;
  const email = overrides.email ?? `test+${crypto.randomUUID()}@example.com`;
  const display_name = overrides.display_name ?? 'Test User';

  const user = await sql.begin(async (tx) => {
    const [created] = await tx<{ id: string }[]>`
      INSERT INTO users (username, email, password_hash, display_name)
      VALUES (${username}, ${email}, ${password_hash}, ${display_name})
      RETURNING id
    `;
    const [calendar] = await tx<{ id: string }[]>`
      INSERT INTO calendars (owner_id, personal_user_id, name, color, is_default)
      VALUES (${created.id}, ${created.id}, ${`${display_name}'s Calendar`}, '#2E6F40', TRUE)
      RETURNING id
    `;
    await tx`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${created.id}, 'owner', now())`;
    await tx`UPDATE users SET
      default_event_calendar_id = ${calendar.id},
      default_task_calendar_id = ${calendar.id},
      default_memo_calendar_id = ${calendar.id}
      WHERE id = ${created.id}`;
    return created;
  });
  return { id: user.id, username, email, password, display_name };
}
