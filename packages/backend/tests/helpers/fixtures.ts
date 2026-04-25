import { getTestDb } from './db.js';
import crypto from 'crypto';
import argon2 from 'argon2';

export interface TestUser {
  id: string;
  email: string;
  password: string;
  display_name: string;
}

export async function createTestUser(overrides: Partial<TestUser> = {}): Promise<TestUser> {
  const sql = getTestDb();
  const password = overrides.password ?? 'TestPassword123!';
  const password_hash = await argon2.hash(password, { type: argon2.argon2id, memoryCost: 65536, timeCost: 3 });
  const email = overrides.email ?? `test+${crypto.randomUUID()}@example.com`;
  const display_name = overrides.display_name ?? 'Test User';

  const rows = await sql<{ id: string }[]>`
    INSERT INTO users (email, password_hash, display_name) VALUES (${email}, ${password_hash}, ${display_name}) RETURNING id
  `;
  return { id: rows[0].id, email, password, display_name };
}
