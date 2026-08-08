import { getDb } from '../db/index.js';

export interface DbReaction {
  event_id: string;
  user_id: string;
  emoji: string;
  created_at: Date;
}

/** Idempotent insert. Returns true if a new row was added. */
export async function addReaction(eventId: string, userId: string, emoji: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ event_id: string }[]>`
    INSERT INTO event_reactions (event_id, user_id, emoji)
    VALUES (${eventId}, ${userId}, ${emoji})
    ON CONFLICT (event_id, user_id, emoji) DO NOTHING
    RETURNING event_id
  `;
  return rows.length > 0;
}

/** Removes the (event,user,emoji) row. Returns true if a row was deleted. */
export async function removeReaction(eventId: string, userId: string, emoji: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ event_id: string }[]>`
    DELETE FROM event_reactions
     WHERE event_id = ${eventId} AND user_id = ${userId} AND emoji = ${emoji}
    RETURNING event_id
  `;
  return rows.length > 0;
}

export async function listReactionsForEvent(eventId: string): Promise<DbReaction[]> {
  const sql = getDb();
  return sql<DbReaction[]>`
    SELECT event_id, user_id, emoji, created_at
      FROM event_reactions
     WHERE event_id = ${eventId}
     ORDER BY emoji ASC, created_at ASC
  `;
}
