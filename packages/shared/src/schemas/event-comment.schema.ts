import { z } from 'zod';

export const EventCommentSchema = z.object({
  id: z.string().uuid(),
  event_id: z.string().uuid(),
  author_id: z.string().uuid(),
  body: z.string().min(1).max(4000),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
});

export type EventComment = z.infer<typeof EventCommentSchema>;

export const CreateEventCommentSchema = z.object({
  client_request_id: z.string().uuid().optional(),
  body: z.string().min(1).max(4000),
});

export type CreateEventComment = z.infer<typeof CreateEventCommentSchema>;

export const UpdateEventCommentSchema = z.object({
  body: z.string().min(1).max(4000),
});

export type UpdateEventComment = z.infer<typeof UpdateEventCommentSchema>;

/**
 * Cursor-paginated list of comments. The cursor is the ISO-8601 `created_at`
 * of the oldest item already received; the server returns the next-older page.
 * When `next_cursor` is null, no more pages exist.
 */
export const EventCommentPageSchema = z.object({
  items: z.array(EventCommentSchema),
  next_cursor: z.string().datetime().nullable(),
});

export type EventCommentPage = z.infer<typeof EventCommentPageSchema>;
