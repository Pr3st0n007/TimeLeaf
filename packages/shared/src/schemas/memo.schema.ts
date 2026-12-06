import { z } from 'zod';

/**
 * Keep/Memo — an unscheduled note attached to a calendar (TimeTree-style).
 * Memos are visible to all accepted calendar members; only the author or
 * the calendar owner may edit or delete one.
 *
 * `version` is the memo-text version used for optimistic locking. It changes
 * only when the memo text changes or the memo is deleted; comments and
 * reactions never change it.
 */
export const MemoSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid(),
  author_id: z.string().uuid(),
  author_name: z.string(),
  body: z.string().min(1).max(2000),
  version: z.number().int().positive(),
  comments_count: z.number().int().nonnegative().optional(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export type Memo = z.infer<typeof MemoSchema>;

export const CreateMemoSchema = z.object({
  /** Stable client-generated key; a replay with the same key returns the original memo. */
  client_request_id: z.string().uuid().optional(),
  body: z.string().min(1).max(2000),
});

export type CreateMemo = z.infer<typeof CreateMemoSchema>;

export const UpdateMemoSchema = z.object({
  body: z.string().min(1).max(2000),
  /** Version the client based its edit on. Omitting it keeps legacy last-write-wins. */
  version: z.number().int().positive().optional(),
});

export type UpdateMemo = z.infer<typeof UpdateMemoSchema>;

export const DeleteMemoQuerySchema = z.object({
  version: z.coerce.number().int().positive().optional(),
});

export type DeleteMemoQuery = z.infer<typeof DeleteMemoQuerySchema>;
