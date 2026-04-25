import { getDb } from '../db/index.js';

export interface DbTask {
  id: string;
  calendar_id: string | null;
  created_by: string;
  assigned_to: string | null;
  title: string;
  description: string | null;
  priority: string;
  due_date: string | null;
  due_time: string | null;
  status: string;
  linked_event_id: string | null;
  version: number;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

export async function listTasks(params: {
  userId: string;
  status?: string;
  assignee?: string;
  calendarId?: string;
  due?: string;
}): Promise<DbTask[]> {
  const sql = getDb();
  const now = new Date();
  const todayStr = now.toISOString().split('T')[0];
  const weekEnd = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000).toISOString().split('T')[0];

  return sql<DbTask[]>`
    SELECT t.* FROM tasks t
    LEFT JOIN calendar_members cm ON cm.calendar_id = t.calendar_id AND cm.user_id = ${params.userId}
    WHERE t.deleted_at IS NULL
      AND (t.created_by = ${params.userId} OR t.assigned_to = ${params.userId} OR (cm.accepted_at IS NOT NULL))
      AND (${params.status ?? null}::text IS NULL OR t.status = ${params.status ?? null})
      AND (${params.assignee ?? null}::text IS NULL OR t.assigned_to = ${params.assignee ?? null}::uuid)
      AND (${params.calendarId ?? null}::text IS NULL OR t.calendar_id = ${params.calendarId ?? null}::uuid)
      AND (
        ${params.due ?? null}::text IS NULL
        OR (${params.due ?? null}::text = 'today' AND t.due_date = ${todayStr})
        OR (${params.due ?? null}::text = 'week' AND t.due_date >= ${todayStr} AND t.due_date <= ${weekEnd})
        OR (${params.due ?? null}::text = 'overdue' AND t.due_date < ${todayStr} AND t.status NOT IN ('done', 'cancelled'))
      )
    ORDER BY t.due_date ASC NULLS LAST, t.created_at DESC
  `;
}

export async function findTaskById(id: string): Promise<DbTask | null> {
  const sql = getDb();
  const rows = await sql<DbTask[]>`SELECT * FROM tasks WHERE id = ${id} AND deleted_at IS NULL LIMIT 1`;
  return rows[0] ?? null;
}

export async function createTask(params: {
  calendar_id?: string | null;
  created_by: string;
  assigned_to?: string | null;
  title: string;
  description?: string | null;
  priority?: string;
  due_date?: string | null;
  due_time?: string | null;
  linked_event_id?: string | null;
}): Promise<DbTask> {
  const sql = getDb();
  const rows = await sql<DbTask[]>`
    INSERT INTO tasks (calendar_id, created_by, assigned_to, title, description, priority, due_date, due_time, linked_event_id)
    VALUES (
      ${params.calendar_id ?? null}, ${params.created_by}, ${params.assigned_to ?? null},
      ${params.title}, ${params.description ?? null}, ${params.priority ?? 'medium'},
      ${params.due_date ?? null}, ${params.due_time ?? null}, ${params.linked_event_id ?? null}
    )
    RETURNING *
  `;
  return rows[0];
}

export async function updateTaskWithVersionCheck(
  id: string,
  version: number,
  params: {
    assigned_to?: string | null;
    title?: string;
    description?: string | null;
    priority?: string;
    due_date?: string | null;
    due_time?: string | null;
    status?: string;
    linked_event_id?: string | null;
  },
): Promise<DbTask | null> {
  const sql = getDb();
  const rows = await sql<DbTask[]>`
    UPDATE tasks SET
      assigned_to = CASE WHEN ${params.assigned_to !== undefined}::boolean THEN ${params.assigned_to ?? null} ELSE assigned_to END,
      title = COALESCE(${params.title ?? null}, title),
      description = CASE WHEN ${params.description !== undefined}::boolean THEN ${params.description ?? null} ELSE description END,
      priority = COALESCE(${params.priority ?? null}, priority),
      due_date = CASE WHEN ${params.due_date !== undefined}::boolean THEN ${params.due_date ?? null} ELSE due_date END,
      due_time = CASE WHEN ${params.due_time !== undefined}::boolean THEN ${params.due_time ?? null} ELSE due_time END,
      status = COALESCE(${params.status ?? null}, status),
      linked_event_id = CASE WHEN ${params.linked_event_id !== undefined}::boolean THEN ${params.linked_event_id ?? null} ELSE linked_event_id END,
      version = version + 1,
      updated_at = now()
    WHERE id = ${id} AND version = ${version} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function softDeleteTask(id: string): Promise<void> {
  const sql = getDb();
  await sql`UPDATE tasks SET deleted_at = now(), updated_at = now() WHERE id = ${id}`;
}
