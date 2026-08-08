import { getDb } from '../db/index.js';

export interface DbSubtask {
  id: string;
  task_id: string;
  created_by: string;
  title: string;
  is_done: boolean;
  position: number;
  created_at: Date;
  updated_at: Date;
}

export async function listSubtasks(taskId: string): Promise<DbSubtask[]> {
  const sql = getDb();
  return sql<DbSubtask[]>`
    SELECT * FROM task_subtasks WHERE task_id = ${taskId} ORDER BY position ASC, created_at ASC
  `;
}

export async function createSubtask(params: {
  task_id: string;
  created_by: string;
  title: string;
  position?: number;
}): Promise<DbSubtask> {
  const sql = getDb();
  const rows = await sql<DbSubtask[]>`
    INSERT INTO task_subtasks (task_id, created_by, title, position)
    VALUES (${params.task_id}, ${params.created_by}, ${params.title}, ${params.position ?? 0})
    RETURNING *
  `;
  return rows[0];
}

export async function updateSubtask(
  id: string,
  taskId: string,
  params: { title?: string; is_done?: boolean; position?: number },
): Promise<DbSubtask | null> {
  const sql = getDb();
  const rows = await sql<DbSubtask[]>`
    UPDATE task_subtasks SET
      title = COALESCE(${params.title ?? null}, title),
      is_done = CASE WHEN ${params.is_done !== undefined}::boolean THEN ${params.is_done ?? false} ELSE is_done END,
      position = COALESCE(${params.position ?? null}::integer, position),
      updated_at = now()
    WHERE id = ${id} AND task_id = ${taskId}
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function deleteSubtask(id: string, taskId: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    DELETE FROM task_subtasks WHERE id = ${id} AND task_id = ${taskId} RETURNING id
  `;
  return rows.length > 0;
}
