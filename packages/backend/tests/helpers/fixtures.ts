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

  const rows = await sql<{ id: string }[]>`
    INSERT INTO users (username, email, password_hash, display_name)
    VALUES (${username}, ${email}, ${password_hash}, ${display_name})
    RETURNING id
  `;
  return { id: rows[0].id, username, email, password, display_name };
}
