import { z } from 'zod';

/**
 * Single reaction row stored in the database. Composite primary key is
 * (event_id, user_id, emoji) — a user may add multiple distinct emojis to
 * the same event but adding the same emoji twice is a no-op.
 */
export const EventReactionSchema = z.object({
  event_id: z.string().uuid(),
  user_id: z.string().uuid(),
  emoji: z.string().min(1).max(16),
  created_at: z.string().datetime(),
});

export type EventReaction = z.infer<typeof EventReactionSchema>;

/** Payload accepted by POST /events/:id/reactions */
export const ReactionAddSchema = z.object({
  emoji: z.string().min(1).max(16),
});

export type ReactionAdd = z.infer<typeof ReactionAddSchema>;

/**
 * Aggregate exposed to clients: one entry per distinct emoji on the event.
 * `users` is bounded to keep the payload small even for very popular
 * reactions; the full count is always available via `count`.
 */
export const EventReactionAggregateSchema = z.object({
  emoji: z.string().min(1).max(16),
  count: z.number().int().nonnegative(),
  reactedByMe: z.boolean(),
  users: z.array(z.string().uuid()).max(20),
});

export type EventReactionAggregate = z.infer<typeof EventReactionAggregateSchema>;

/** SSE payload broadcast on add/remove. */
export const ReactionChangedFrameSchema = z.object({
  eventId: z.string().uuid(),
  aggregate: z.array(EventReactionAggregateSchema),
});

export type ReactionChangedFrame = z.infer<typeof ReactionChangedFrameSchema>;
