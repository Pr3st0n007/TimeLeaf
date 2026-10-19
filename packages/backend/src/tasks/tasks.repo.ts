import { getDb } from '../db/index.js';
import type postgres from 'postgres';

type TaskDatabase = ReturnType<typeof getDb> | postgres.TransactionSql;

export interface DbTask {
  id: string;
  calendar_id: string;
  created_by: string;
  assigned_to: string | null;
  assignee_ids: string[];
  person_assignee_ids: string[];
  title: string;
  description: string | null;
  priority: string;
  due_date: string | null;
  due_time: string | null;
  status: string;
  linked_event_id: string | null;
  recurrence_rule: string | null;
  recurrence_until: Date | null;
  recurrence_exceptions: Date[];
  parent_task_id: string | null;
  reminder_offsets: number[];
  version: number;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

/**
 * Build a safe PostgreSQL integer array literal from validated integers.
 * Values must come from Zod z.number().int() — no user-supplied raw strings.
 */
function intArraySql(nums: number[]): string {
  if (nums.length === 0) return "ARRAY[]::integer[]";
  return `ARRAY[${nums.map((n) => Math.floor(n)).join(',')}]::integer[]`;
}

/**
 * Build a safe PostgreSQL timestamptz array literal from Zod-validated ISO datetime strings.
 * Values must come from Zod z.string().datetime() — no user-supplied raw strings.
 */
function tsArraySql(isoStrings: (string | Date)[]): string {
  if (isoStrings.length === 0) return "ARRAY[]::timestamptz[]";
  const escaped = isoStrings.map((s) => {
    const iso = s instanceof Date ? s.toISOString() : s;
    // Strip any single quotes for safety (ISO dates never contain them).
    return `'${iso.replace(/'/g, '')}'`;
  });
  return `ARRAY[${escaped.join(',')}]::timestamptz[]`;
}

export async function listTasks(params: {
  userId: string;
  status?: string;
  assignee?: string;
  calendarId?: string;
  due?: string;
  dueFrom?: string;
  dueTo?: string;
}): Promise<DbTask[]> {
  const sql = getDb();
  const now = new Date();
  const todayStr = now.toISOString().split('T')[0];
  const weekEnd = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000).toISOString().split('T')[0];

  return sql<DbTask[]>`
    SELECT
      t.*,
      COALESCE((
        SELECT array_agg(ta.user_id ORDER BY ta.created_at, ta.user_id)
        FROM task_assignees ta WHERE ta.task_id = t.id
      ), ARRAY[]::uuid[]) AS assignee_ids,
      COALESCE((
        SELECT array_agg(tpa.person_id ORDER BY tpa.created_at, tpa.person_id)
        FROM task_person_assignees tpa WHERE tpa.task_id = t.id
      ), ARRAY[]::uuid[]) AS person_assignee_ids
    FROM tasks t
    JOIN calendars c ON c.id = t.calendar_id AND c.deleted_at IS NULL
    LEFT JOIN calendar_members cm ON cm.calendar_id = t.calendar_id AND cm.user_id = ${params.userId}
    LEFT JOIN group_members gm ON gm.group_id = c.group_id AND gm.person_id = ${params.userId} AND gm.accepted_at IS NOT NULL
    WHERE t.deleted_at IS NULL
      AND (cm.accepted_at IS NOT NULL OR gm.accepted_at IS NOT NULL)
      AND (${params.status ?? null}::text IS NULL OR t.status = ${params.status ?? null})
      AND (
        ${params.assignee ?? null}::text IS NULL
        OR EXISTS (
          SELECT 1 FROM task_assignees ta
          WHERE ta.task_id = t.id AND ta.user_id = ${params.assignee ?? null}::uuid
        )
      )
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
  const rows = await sql<DbTask[]>`
    SELECT
      t.*,
      COALESCE((
        SELECT array_agg(ta.user_id ORDER BY ta.created_at, ta.user_id)
        FROM task_assignees ta WHERE ta.task_id = t.id
      ), ARRAY[]::uuid[]) AS assignee_ids,
      COALESCE((
        SELECT array_agg(tpa.person_id ORDER BY tpa.created_at, tpa.person_id)
        FROM task_person_assignees tpa WHERE tpa.task_id = t.id
      ), ARRAY[]::uuid[]) AS person_assignee_ids
    FROM tasks t
    WHERE t.id = ${id} AND t.deleted_at IS NULL LIMIT 1
  `;
  return rows[0] ?? null;
}

async function insertTask(params: {
  calendar_id?: string | null;
  created_by: string;
  assigned_to?: string | null;
  assignee_ids?: string[];
  person_assignee_ids?: string[];
  title: string;
  description?: string | null;
  priority?: string;
  due_date?: string | null;
  due_time?: string | null;
  status?: string;
  linked_event_id?: string | null;
  recurrence_rule?: string | null;
  recurrence_until?: string | null;
  recurrence_exceptions?: string[];
  parent_task_id?: string | null;
  reminder_offsets?: number[];
}, sql: TaskDatabase): Promise<DbTask> {
  const assigneeIds = [...new Set(params.assignee_ids ?? (params.assigned_to ? [params.assigned_to] : []))];
  const personAssigneeIds = [...new Set(params.person_assignee_ids ?? [])];
  const rows = await sql<DbTask[]>`
    INSERT INTO tasks (
      calendar_id, created_by, assigned_to, title, description, priority,
      due_date, due_time, status, linked_event_id,
      recurrence_rule, recurrence_until, recurrence_exceptions,
      parent_task_id, reminder_offsets
    )
    VALUES (
      ${params.calendar_id ?? null}, ${params.created_by}, ${assigneeIds[0] ?? null},
      ${params.title}, ${params.description ?? null}, ${params.priority ?? 'medium'},
      ${params.due_date ?? null}, ${params.due_time ?? null}, ${params.status ?? 'open'},
      ${params.linked_event_id ?? null},
      ${params.recurrence_rule ?? null},
      ${params.recurrence_until ? new Date(params.recurrence_until) : null},
      ${sql.unsafe(tsArraySql(params.recurrence_exceptions ?? []))},
      ${params.parent_task_id ?? null},
      ${sql.unsafe(intArraySql(params.reminder_offsets ?? []))}
    )
    RETURNING *
  `;
  for (const userId of assigneeIds) {
    await sql`
      INSERT INTO task_assignees (task_id, user_id)
      VALUES (${rows[0].id}, ${userId})
      ON CONFLICT (task_id, user_id) DO NOTHING
    `;
  }
  for (const personId of personAssigneeIds) {
    await sql`
      INSERT INTO task_person_assignees (task_id, person_id)
      VALUES (${rows[0].id}, ${personId})
      ON CONFLICT (task_id, person_id) DO NOTHING
    `;
  }
  return { ...rows[0], assignee_ids: assigneeIds, person_assignee_ids: personAssigneeIds };
}

export async function createTask(params: {
  calendar_id?: string | null;
  created_by: string;
  assigned_to?: string | null;
  assignee_ids?: string[];
  person_assignee_ids?: string[];
  title: string;
  description?: string | null;
  priority?: string;
  due_date?: string | null;
  due_time?: string | null;
  status?: string;
  linked_event_id?: string | null;
  recurrence_rule?: string | null;
  recurrence_until?: string | null;
  recurrence_exceptions?: string[];
  parent_task_id?: string | null;
  reminder_offsets?: number[];
}, database?: TaskDatabase): Promise<DbTask> {
  if (database) return insertTask(params, database);
  return getDb().begin((tx) => insertTask(params, tx));
}

export async function updateTaskWithVersionCheck(
  id: string,
  version: number,
  params: {
    assigned_to?: string | null;
    assignee_ids?: string[];
    person_assignee_ids?: string[];
    title?: string;
    description?: string | null;
    priority?: string;
    due_date?: string | null;
    due_time?: string | null;
    status?: string;
    linked_event_id?: string | null;
    recurrence_rule?: string | null;
    recurrence_until?: string | null;
    recurrence_exceptions?: string[];
    parent_task_id?: string | null;
    reminder_offsets?: number[];
  },
  database?: TaskDatabase,
): Promise<DbTask | null> {
  if (!database) {
    return getDb().begin((tx) => updateTaskWithVersionCheck(id, version, params, tx));
  }
  const sql = database;
  const assigneeIds = params.assignee_ids === undefined
    ? undefined
    : [...new Set(params.assignee_ids)];
  const personAssigneeIds = params.person_assignee_ids === undefined
    ? undefined
    : [...new Set(params.person_assignee_ids)];
  const rows = await sql<DbTask[]>`
    UPDATE tasks SET
      assigned_to = CASE
        WHEN ${assigneeIds !== undefined}::boolean THEN ${assigneeIds?.[0] ?? null}
        WHEN ${params.assigned_to !== undefined}::boolean THEN ${params.assigned_to ?? null}
        ELSE assigned_to
      END,
      title = COALESCE(${params.title ?? null}, title),
      description = CASE WHEN ${params.description !== undefined}::boolean THEN ${params.description ?? null} ELSE description END,
      priority = COALESCE(${params.priority ?? null}, priority),
      due_date = CASE WHEN ${params.due_date !== undefined}::boolean THEN ${params.due_date ?? null} ELSE due_date END,
      due_time = CASE WHEN ${params.due_time !== undefined}::boolean THEN ${params.due_time ?? null} ELSE due_time END,
      status = COALESCE(${params.status ?? null}, status),
      linked_event_id = CASE WHEN ${params.linked_event_id !== undefined}::boolean THEN ${params.linked_event_id ?? null} ELSE linked_event_id END,
      recurrence_rule = CASE WHEN ${params.recurrence_rule !== undefined}::boolean THEN ${params.recurrence_rule ?? null} ELSE recurrence_rule END,
      recurrence_until = CASE WHEN ${params.recurrence_until !== undefined}::boolean THEN ${params.recurrence_until ? new Date(params.recurrence_until) : null} ELSE recurrence_until END,
      recurrence_exceptions = CASE WHEN ${params.recurrence_exceptions !== undefined}::boolean THEN ${sql.unsafe(tsArraySql(params.recurrence_exceptions ?? []))} ELSE recurrence_exceptions END,
      parent_task_id = CASE WHEN ${params.parent_task_id !== undefined}::boolean THEN ${params.parent_task_id ?? null} ELSE parent_task_id END,
      reminder_offsets = CASE WHEN ${params.reminder_offsets !== undefined}::boolean THEN ${sql.unsafe(intArraySql(params.reminder_offsets ?? []))} ELSE reminder_offsets END,
      version = version + 1,
      updated_at = now()
    WHERE id = ${id} AND version = ${version} AND deleted_at IS NULL
    RETURNING *
  `;
  if (!rows[0]) return null;
  if (assigneeIds !== undefined) {
    await sql`DELETE FROM task_assignees WHERE task_id = ${id}`;
    for (const userId of assigneeIds) {
      await sql`
        INSERT INTO task_assignees (task_id, user_id)
        VALUES (${id}, ${userId})
      `;
    }
  }
  if (personAssigneeIds !== undefined) {
    await sql`DELETE FROM task_person_assignees WHERE task_id = ${id}`;
    for (const personId of personAssigneeIds) {
      await sql`
        INSERT INTO task_person_assignees (task_id, person_id)
        VALUES (${id}, ${personId})
      `;
    }
  }
  let currentAssigneeIds: string[];
  if (assigneeIds !== undefined) {
    currentAssigneeIds = assigneeIds;
  } else {
    const assignees = await sql<{ user_id: string }[]>`
      SELECT user_id FROM task_assignees
      WHERE task_id = ${id}
      ORDER BY created_at, user_id
    `;
    currentAssigneeIds = assignees.map((assignee) => assignee.user_id);
  }
  let currentPersonAssigneeIds: string[];
  if (personAssigneeIds !== undefined) {
    currentPersonAssigneeIds = personAssigneeIds;
  } else {
    const assignees = await sql<{ person_id: string }[]>`
      SELECT person_id FROM task_person_assignees
      WHERE task_id = ${id}
      ORDER BY created_at, person_id
    `;
    currentPersonAssigneeIds = assignees.map((assignee) => assignee.person_id);
  }
  return { ...rows[0], assignee_ids: currentAssigneeIds, person_assignee_ids: currentPersonAssigneeIds };
}

export async function completeRecurringTask(
  existing: DbTask,
  version: number,
  changes: Parameters<typeof updateTaskWithVersionCheck>[2],
  next: { dueDate: string; rule: string } | null,
): Promise<{ completed: DbTask; next: DbTask | null } | null> {
  return getDb().begin(async (sql) => {
    const completed = await updateTaskWithVersionCheck(existing.id, version, {
      ...changes,
      status: 'done',
      recurrence_rule: null,
      recurrence_until: null,
      recurrence_exceptions: [],
    }, sql);
    if (!completed) return null;
    if (!next) return { completed, next: null };
    const following = await createTask({
      ...completed,
      status: 'open',
      due_date: next.dueDate,
      recurrence_rule: next.rule,
      recurrence_until: existing.recurrence_until?.toISOString() ?? null,
      recurrence_exceptions: existing.recurrence_exceptions.map((date) => new Date(date).toISOString()),
      parent_task_id: null,
    }, sql);
    await sql`
      INSERT INTO task_subtasks (task_id, created_by, title, position)
      SELECT ${following.id}, created_by, title, position FROM task_subtasks WHERE task_id = ${existing.id}
    `;
    await sql`
      UPDATE tasks SET parent_task_id = ${following.id}, updated_at = now(), version = version + 1
      WHERE parent_task_id = ${existing.id} AND due_date >= ${next.dueDate} AND deleted_at IS NULL
    `;
    return { completed, next: following };
  });
}

export async function updateTaskExceptions(id: string, exceptions: Date[]): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE tasks SET recurrence_exceptions = ${sql.unsafe(tsArraySql(exceptions))}, updated_at = now()
    WHERE id = ${id}
  `;
}

export async function softDeleteTask(id: string): Promise<void> {
  const sql = getDb();
  await sql`UPDATE tasks SET deleted_at = now(), updated_at = now() WHERE id = ${id}`;
}

export async function softDeleteTasksFromDate(parentId: string, fromDate: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE tasks SET deleted_at = now(), updated_at = now()
    WHERE parent_task_id = ${parentId} AND due_date >= ${fromDate} AND deleted_at IS NULL
  `;
}

export async function reparentTasksFromDate(
  oldParentId: string,
  newParentId: string,
  fromDate: string,
): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE tasks
    SET parent_task_id = ${newParentId}, updated_at = now()
    WHERE parent_task_id = ${oldParentId}
      AND due_date >= ${fromDate}::date
      AND deleted_at IS NULL
  `;
}

export async function findTasksByParent(parentId: string): Promise<DbTask[]> {
  const sql = getDb();
  return sql<DbTask[]>`
    SELECT
      t.*,
      COALESCE((
        SELECT array_agg(ta.user_id ORDER BY ta.created_at, ta.user_id)
        FROM task_assignees ta WHERE ta.task_id = t.id
      ), ARRAY[]::uuid[]) AS assignee_ids,
      COALESCE((
        SELECT array_agg(tpa.person_id ORDER BY tpa.created_at, tpa.person_id)
        FROM task_person_assignees tpa WHERE tpa.task_id = t.id
      ), ARRAY[]::uuid[]) AS person_assignee_ids
    FROM tasks t
    WHERE t.parent_task_id = ${parentId} AND t.deleted_at IS NULL
    ORDER BY t.due_date ASC
  `;
}
