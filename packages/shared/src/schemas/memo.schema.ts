import { z } from 'zod';

/**
 * Keep/Memo — an unscheduled note attached to a calendar (TimeTree-style).
 * Memos are visible to all accepted calendar members; only the author or
 * the calendar owner may edit or delete one.
 */
export const MemoSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid(),
  author_id: z.string().uuid(),
  author_name: z.string(),
  body: z.string().min(1).max(2000),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export type Memo = z.infer<typeof MemoSchema>;

export const CreateMemoSchema = z.object({
  body: z.string().min(1).max(2000),
});

export type CreateMemo = z.infer<typeof CreateMemoSchema>;

export const UpdateMemoSchema = z.object({
  body: z.string().min(1).max(2000),
});

export type UpdateMemo = z.infer<typeof UpdateMemoSchema>;
