import { getDb } from '../db/index.js';

export interface DbNotification {
  id: string;
  user_id: string;
  reference_type: string;
  reference_id: string;
  type: string;
  channel: string;
  payload: Record<string, unknown>;
  trigger_at: Date;
  sent_at: Date | null;
  read_at: Date | null;
  created_at: Date;
  updated_at: Date;
}

export async function listNotifications(userId: string): Promise<DbNotification[]> {
  const sql = getDb();
  return sql<DbNotification[]>`
    SELECT * FROM notifications WHERE user_id = ${userId} ORDER BY created_at DESC LIMIT 100
  `;
}

export async function markNotificationRead(id: string, userId: string): Promise<DbNotification | null> {
  const sql = getDb();
  const rows = await sql<DbNotification[]>`
    UPDATE notifications SET read_at = now(), updated_at = now()
    WHERE id = ${id} AND user_id = ${userId}
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function createNotification(params: {
  user_id: string;
  reference_type: string;
  reference_id: string;
  type: string;
  channel: string;
  payload: Record<string, unknown>;
  trigger_at: Date;
}): Promise<DbNotification> {
  const sql = getDb();
  const rows = await sql<DbNotification[]>`
    INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, payload, trigger_at)
    VALUES (
      ${params.user_id}, ${params.reference_type}, ${params.reference_id},
      ${params.type}, ${params.channel}, ${sql.json(params.payload as Parameters<typeof sql.json>[0])}, ${params.trigger_at}
    )
    RETURNING *
  `;
  return rows[0];
}

export async function markAllNotificationsRead(userId: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE notifications SET read_at = now(), updated_at = now()
    WHERE user_id = ${userId} AND read_at IS NULL
  `;
}

export async function countUnreadNotifications(userId: string): Promise<number> {
  const sql = getDb();
  const rows = await sql<[{ count: string }]>`
    SELECT COUNT(*) AS count FROM notifications WHERE user_id = ${userId} AND read_at IS NULL
  `;
  return parseInt(rows[0]?.count ?? '0', 10);
}
