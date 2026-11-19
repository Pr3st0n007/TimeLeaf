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

export async function listCommentReactions(commentId: string): Promise<DbReaction[]> {
  const sql = getDb();
  return sql<DbReaction[]>`
    SELECT comment.event_id, reaction.user_id, reaction.emoji, reaction.created_at
    FROM event_comment_reactions reaction
    JOIN event_comments comment ON comment.id = reaction.comment_id
    WHERE reaction.comment_id = ${commentId} AND comment.deleted_at IS NULL
    ORDER BY reaction.emoji, reaction.created_at
  `;
}

export async function addCommentReaction(commentId: string, userId: string, emoji: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    INSERT INTO event_comment_reactions (comment_id, user_id, emoji)
    SELECT id, ${userId}, ${emoji} FROM event_comments
    WHERE id = ${commentId} AND deleted_at IS NULL
    ON CONFLICT (comment_id, user_id, emoji) DO NOTHING
    RETURNING comment_id AS id
  `;
  return rows.length > 0;
}

export async function removeCommentReaction(commentId: string, userId: string, emoji: string): Promise<void> {
  const sql = getDb();
  await sql`
    DELETE FROM event_comment_reactions
    WHERE comment_id = ${commentId} AND user_id = ${userId} AND emoji = ${emoji}
  `;
}

export async function listReactionPeople(eventId: string, commentId: string | null, emoji: string, cursor: string | null) {
  const sql = getDb();
  if (commentId) {
    return sql<{ id: string; display_name: string }[]>`
      SELECT person.id, person.display_name
      FROM event_comment_reactions reaction
      JOIN users person ON person.id = reaction.user_id
      WHERE reaction.comment_id = ${commentId} AND reaction.emoji = ${emoji}
        AND (${cursor}::uuid IS NULL OR person.id > ${cursor}::uuid)
      ORDER BY person.id LIMIT 51
    `;
  }
  return sql<{ id: string; display_name: string }[]>`
    SELECT person.id, person.display_name
    FROM event_reactions reaction
    JOIN users person ON person.id = reaction.user_id
    WHERE reaction.event_id = ${eventId} AND reaction.emoji = ${emoji}
      AND (${cursor}::uuid IS NULL OR person.id > ${cursor}::uuid)
    ORDER BY person.id LIMIT 51
  `;
}
