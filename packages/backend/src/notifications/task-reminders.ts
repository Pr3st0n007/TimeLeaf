import { taskDb } from '../tasks/tasks.repo.js';
import type { DbTask } from '../tasks/tasks.repo.js';

/**
 * Schedule reminder notifications for a task.
 * For each offset in `reminder_offsets`, inserts a notification row that
 * fires `offset` minutes before the task's due date (and due_time if set).
 * Existing reminders for this task+user are replaced.
 */
export async function scheduleTaskReminders(task: DbTask, userId: string): Promise<void> {
  if (!task.due_date || !task.reminder_offsets || task.reminder_offsets.length === 0) return;

  const sql = taskDb();

  // Build due datetime from due_date + optional due_time (default 00:00 UTC).
  const dueStr = task.due_time ? `${task.due_date}T${task.due_time}Z` : `${task.due_date}T00:00:00Z`;
  const dueMs = new Date(dueStr).getTime();
  if (isNaN(dueMs)) return;

  // Remove existing task reminder notifications for this user.
  await sql`
    DELETE FROM notifications
    WHERE reference_type = 'task' AND reference_id = ${task.id}
      AND user_id = ${userId} AND type = 'reminder' AND sent_at IS NULL
  `;

  for (const offset of task.reminder_offsets) {
    if (offset < 0) continue;
    const triggerAt = new Date(dueMs - offset * 60 * 1000);
    const payload = sql.json({ title: task.title, offset_min: offset } as Parameters<typeof sql.json>[0]);
    await sql`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, payload, trigger_at, created_at
      )
      VALUES (${userId}, 'task', ${task.id}, 'reminder', 'push', ${payload}, ${triggerAt}, ${triggerAt})
    `;
  }
}

/**
 * Cancel all pending reminder notifications for a task (e.g. on delete or due_date removal).
 */
export async function cancelTaskReminders(taskId: string): Promise<void> {
  const sql = taskDb();
  await sql`
    DELETE FROM notifications
    WHERE reference_type = 'task' AND reference_id = ${taskId}
      AND type = 'reminder' AND sent_at IS NULL
  `;
}
