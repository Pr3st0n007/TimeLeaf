import { readFileSync } from 'node:fs';
import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { bootstrapTestDbSchema, cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';

const MIGRATION_PATH = 'src/db/migrations/023_user_german_states.sql';
const ROLLBACK = Symbol('rollback');

function splitMigration(): { up: string; down: string } {
  const [up, down] = readFileSync(MIGRATION_PATH, 'utf8').split('-- down:');
  return { up, down };
}

/** Rolls back so the shared test DB is left untouched. */
async function inRolledBackTransaction(work: (tx: ReturnType<typeof getTestDb>) => Promise<void>): Promise<void> {
  const sql = getTestDb();
  try {
    await sql.begin(async (tx) => {
      await work(tx as unknown as ReturnType<typeof getTestDb>);
      throw ROLLBACK;
    });
  } catch (error) {
    if (error !== ROLLBACK) throw error;
  }
}

beforeAll(async () => {
  await bootstrapTestDbSchema();
});

afterAll(async () => {
  await closeTestDb();
});

beforeEach(async () => {
  await cleanupTestDb();
});

describe('migration 023_user_german_states', () => {
  it('backfills german_states from the legacy german_state and is idempotent', async () => {
    const user = await createTestUser({ email: 'legacy-backfill@example.com' });

    await inRolledBackTransaction(async (tx) => {
      await tx`UPDATE users SET german_state = 'BY', german_states = '{}' WHERE id = ${user.id}`;
      await tx.unsafe(splitMigration().up);

      const [row] = await tx<{ german_states: string[]; german_state: string }[]>`
        SELECT german_states, german_state FROM users WHERE id = ${user.id}
      `;
      expect(row.german_states).toEqual(['BY']);
      expect(row.german_state).toBe('BY');

      await tx`UPDATE users SET german_states = ARRAY['BE','HE']::VARCHAR(2)[] WHERE id = ${user.id}`;
      await tx.unsafe(splitMigration().up);
      const [again] = await tx<{ german_states: string[] }[]>`SELECT german_states FROM users WHERE id = ${user.id}`;
      expect(again.german_states.sort()).toEqual(['BE', 'HE']);
    });
  });

  it('enforces the 16-code allow-list via users_german_states_check', async () => {
    const user = await createTestUser({ email: 'check-states@example.com' });

    await inRolledBackTransaction(async (tx) => {
      await tx.unsafe(splitMigration().up);
      await expect(
        tx`UPDATE users SET german_states = ARRAY['XX']::VARCHAR(2)[] WHERE id = ${user.id}`,
      ).rejects.toThrow();
    });
  });

  it('down removes the column and up restores it with the backfill', async () => {
    const user = await createTestUser({ email: 'roundtrip@example.com' });

    await inRolledBackTransaction(async (tx) => {
      const { up, down } = splitMigration();
      await tx`UPDATE users SET german_state = 'NW', german_states = '{}' WHERE id = ${user.id}`;
      await tx.unsafe(down);
      const [gone] = await tx<{ count: string }[]>`
        SELECT count(*)::text AS count FROM information_schema.columns
        WHERE table_name = 'users' AND column_name = 'german_states'
      `;
      expect(gone.count).toBe('0');

      await tx.unsafe(up);
      const [row] = await tx<{ german_states: string[] }[]>`SELECT german_states FROM users WHERE id = ${user.id}`;
      expect(row.german_states).toEqual(['NW']);
    });
  });
});
