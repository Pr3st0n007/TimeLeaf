import { afterAll, beforeEach, describe, expect, it } from '@jest/globals';
import { closeDb, ensureSchemaCompatibility } from '../../src/db/index.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';

afterAll(async () => {
  await closeDb();
  await closeTestDb();
});

beforeEach(async () => {
  await cleanupTestDb();
});

describe('schema compatibility', () => {
  it('repairs an upgraded notification constraint repeatedly without deleting rows', async () => {
    const user = await createTestUser();
    const sql = getTestDb();
    await sql`
      ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check
    `;
    await sql`ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(16)`;
    await sql`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, payload, trigger_at
      )
      VALUES (
        ${user.id}, 'event', ${crypto.randomUUID()}, 'legacy_custom',
        'browser', ${sql.json({})}, now()
      )
    `;
    await sql`
      ALTER TABLE notifications
      ADD CONSTRAINT notifications_type_check
      CHECK (type IN ('reminder', 'invite', 'update')) NOT VALID
    `;

    await ensureSchemaCompatibility();
    await closeDb();
    await ensureSchemaCompatibility();

    const [definition] = await sql<{
      data_type: string;
      character_maximum_length: number;
      constraint_definition: string;
    }[]>`
      SELECT
        columns.data_type,
        columns.character_maximum_length,
        pg_get_constraintdef(constraints.oid) AS constraint_definition
      FROM information_schema.columns columns
      JOIN pg_constraint constraints
        ON constraints.conrelid = 'notifications'::regclass
       AND constraints.conname = 'notifications_type_check'
      WHERE columns.table_schema = 'public'
        AND columns.table_name = 'notifications'
        AND columns.column_name = 'type'
    `;
    expect(definition.character_maximum_length).toBe(32);
    expect(definition.constraint_definition).toContain('event_activity');

    const legacyRows = await sql<{ count: string }[]>`
      SELECT COUNT(*)::text AS count
      FROM notifications
      WHERE type = 'legacy_custom'
    `;
    expect(legacyRows[0].count).toBe('1');

    const inserted = await sql<{ type: string }[]>`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, payload, trigger_at
      )
      VALUES (
        ${user.id}, 'event', ${crypto.randomUUID()}, 'event_activity',
        'browser', ${sql.json({})}, now()
      )
      RETURNING type
    `;
    expect(inserted[0].type).toBe('event_activity');
  });
});
