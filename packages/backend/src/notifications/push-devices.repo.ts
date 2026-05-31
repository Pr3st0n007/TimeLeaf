import { getDb } from '../db/index.js';

export interface DbPushDevice {
  id: string;
  user_id: string;
  endpoint: string;
  instance_id: string;
  created_at: Date;
  last_seen_at: Date;
}

/**
 * Upsert a push device keyed by instance_id. A given instance can move
 * between users (e.g. user logs out and another user logs in on the same
 * device), so we overwrite user_id and endpoint on conflict.
 */
export async function upsertPushDevice(params: {
  userId: string;
  endpoint: string;
  instanceId: string;
}): Promise<DbPushDevice> {
  const sql = getDb();
  const rows = await sql<DbPushDevice[]>`
    INSERT INTO push_devices (user_id, endpoint, instance_id)
    VALUES (${params.userId}, ${params.endpoint}, ${params.instanceId})
    ON CONFLICT (instance_id) DO UPDATE
      SET endpoint     = EXCLUDED.endpoint,
          user_id      = EXCLUDED.user_id,
          last_seen_at = now()
    RETURNING *
  `;
  return rows[0]!;
}

export async function deletePushDeviceByInstance(
  userId: string,
  instanceId: string,
): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    DELETE FROM push_devices
    WHERE instance_id = ${instanceId} AND user_id = ${userId}
    RETURNING id
  `;
  return rows.length > 0;
}

export async function deletePushDeviceById(id: string): Promise<void> {
  const sql = getDb();
  await sql`DELETE FROM push_devices WHERE id = ${id}`;
}

export async function listPushDevicesForUser(userId: string): Promise<DbPushDevice[]> {
  const sql = getDb();
  return sql<DbPushDevice[]>`
    SELECT * FROM push_devices WHERE user_id = ${userId}
  `;
}
