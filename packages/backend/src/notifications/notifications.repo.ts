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
