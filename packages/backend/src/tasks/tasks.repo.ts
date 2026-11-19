import { getDb } from '../db/index.js';
import type postgres from 'postgres';
import { randomUUID } from 'node:crypto';
import { AsyncLocalStorage } from 'node:async_hooks';

type TaskDatabase = ReturnType<typeof getDb> | postgres.TransactionSql;
const transaction = new AsyncLocalStorage<postgres.TransactionSql>();
export const taskDb = (): TaskDatabase => transaction.getStore() ?? getDb();

// Serialize all mutations in a series, including overrides and split segments.
// The transaction also makes a scoped edit and its exception/child atomic.
let activeMutations = 0;
const mutationWaiters: (() => void)[] = [];

export async function withTaskMutation<T>(seriesId: string, action: () => Promise<T>): Promise<T> {
  // Authorization/person lookups use the shared ten-connection pool. Reserve
  // capacity for them rather than letting advisory-lock waiters occupy it all.
  if (activeMutations < 4) activeMutations++;
  else await new Promise<void>((resolve) => mutationWaiters.push(resolve));
  try {
    return await getDb().begin(async (sql) => {
      await sql`SELECT pg_advisory_xact_lock(hashtextextended(${seriesId}, 0))`;
      return transaction.run(sql, action);
    }) as T;
  } finally {
    const next = mutationWaiters.shift();
    if (next) next();
    else activeMutations--;
  }
}

export interface DbTask {
  id: string;
  calendar_id: string;
  assignee_group_id: string | null;
  created_by: string;
  assigned_to: string | null;
  assignee_ids: string[];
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
  recurrence_series_id?: string | null;
  occurrence_due_date?: string | null;
  can_complete?: boolean;
  series_order_date?: string | null;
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
  const sql = taskDb();
  const now = new Date();
  const todayStr = now.toISOString().split('T')[0];
  const weekEnd = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000).toISOString().split('T')[0];

  return sql<DbTask[]>`
    SELECT
      t.*,
      to_char(t.due_date, 'YYYY-MM-DD') AS due_date,
      to_char(t.occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date,
      ARRAY(
        SELECT DISTINCT assignments.person_id FROM (
          SELECT ta.person_id FROM task_assignees ta WHERE ta.task_id = t.id
          UNION ALL
          SELECT gm.person_id FROM group_members gm
          WHERE gm.group_id = t.assignee_group_id AND gm.accepted_at IS NOT NULL
        ) assignments ORDER BY assignments.person_id
      ) AS assignee_ids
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
          JOIN persons p ON p.id = ta.person_id
          WHERE ta.task_id = t.id
            AND (ta.person_id = ${params.assignee ?? null}::uuid OR p.user_id = ${params.assignee ?? null}::uuid)
        )
        OR EXISTS (
          SELECT 1 FROM group_members gm
          WHERE gm.group_id = t.assignee_group_id AND gm.accepted_at IS NOT NULL
            AND gm.person_id = ${params.assignee ?? null}::uuid
        )
        OR EXISTS (
          SELECT 1 FROM group_members gm
          WHERE gm.group_id = t.assignee_group_id AND gm.accepted_at IS NOT NULL
            AND gm.person_id = ${params.assignee ?? null}::uuid
        )
      )
      AND (${params.calendarId ?? null}::text IS NULL OR t.calendar_id = ${params.calendarId ?? null}::uuid)
      AND (
        ${params.due ?? null}::text IS NULL
        OR (${params.due ?? null}::text = 'today' AND t.due_date = ${todayStr})
        OR (${params.due ?? null}::text = 'week' AND t.due_date >= ${todayStr} AND t.due_date <= ${weekEnd})
        OR (${params.due ?? null}::text = 'overdue' AND t.due_date < ${todayStr} AND t.status NOT IN ('done', 'cancelled'))
        OR (t.recurrence_rule IS NOT NULL AND t.status NOT IN ('done', 'cancelled'))
      )
    ORDER BY t.due_date ASC NULLS LAST, t.created_at DESC
  `;
}

export async function findTaskById(id: string, includeDeleted = false): Promise<DbTask | null> {
  const sql = taskDb();
  const rows = await sql<DbTask[]>`
    SELECT
      t.*,
      to_char(t.due_date, 'YYYY-MM-DD') AS due_date,
      to_char(t.occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date,
      ARRAY(
        SELECT DISTINCT assignments.person_id FROM (
          SELECT ta.person_id FROM task_assignees ta WHERE ta.task_id = t.id
          UNION ALL
          SELECT gm.person_id FROM group_members gm
          WHERE gm.group_id = t.assignee_group_id AND gm.accepted_at IS NOT NULL
        ) assignments ORDER BY assignments.person_id
      ) AS assignee_ids
    FROM tasks t
    WHERE t.id = ${id} AND (${includeDeleted}::boolean OR t.deleted_at IS NULL) LIMIT 1
  `;
  return rows[0] ?? null;
}

async function insertTask(params: {
  client_request_id?: string;
  calendar_id?: string | null;
  assignee_group_id?: string | null;
  created_by: string;
  assigned_to?: string | null;
  assignee_ids?: string[];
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
  recurrence_series_id?: string | null;
  occurrence_due_date?: string | null;
  reminder_offsets?: number[];
}, sql: TaskDatabase): Promise<DbTask> {
  const assigneeIds = params.assignee_group_id ? [] : [...new Set(params.assignee_ids ?? [])];
  const id = randomUUID();
  const rows = await sql<DbTask[]>`
    INSERT INTO tasks (
      id, client_request_id, calendar_id, assignee_group_id, created_by, assigned_to, title, description, priority,
      due_date, due_time, status, linked_event_id,
      recurrence_rule, recurrence_until, recurrence_exceptions,
      parent_task_id, recurrence_series_id, occurrence_due_date, reminder_offsets
    )
    VALUES (
      ${id}, ${params.client_request_id ?? null}, ${params.calendar_id ?? null}, ${params.assignee_group_id ?? null}, ${params.created_by},
      (SELECT user_id FROM persons WHERE id = ${assigneeIds[0] ?? null}::uuid),
      ${params.title}, ${params.description ?? null}, ${params.priority ?? 'medium'},
      ${params.due_date ?? null}, ${params.due_time ?? null}, ${params.status ?? 'open'},
      ${params.linked_event_id ?? null},
      ${params.recurrence_rule ?? null},
      ${params.recurrence_until ? new Date(params.recurrence_until) : null},
      ${sql.unsafe(tsArraySql(params.recurrence_exceptions ?? []))},
      ${params.parent_task_id ?? null}, ${params.recurrence_series_id ?? (params.recurrence_rule ? id : null)}, ${params.occurrence_due_date ?? null},
      ${sql.unsafe(intArraySql(params.reminder_offsets ?? []))}
    )
    ON CONFLICT (created_by, client_request_id) WHERE client_request_id IS NOT NULL DO NOTHING
    RETURNING id, calendar_id, assignee_group_id, created_by, assigned_to, title, description,
      priority, to_char(due_date, 'YYYY-MM-DD') AS due_date, due_time, status, linked_event_id,
      recurrence_rule, recurrence_until, recurrence_exceptions, parent_task_id, recurrence_series_id,
      to_char(occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date, reminder_offsets, version,
      created_at, updated_at, deleted_at
  `;
  if (!rows[0]) {
    if (!params.client_request_id) throw new Error('Task insert returned no row');
    const [existing] = await sql<DbTask[]>`
      SELECT t.id, t.calendar_id, t.assignee_group_id, t.created_by, t.assigned_to,
        t.title, t.description, t.priority, to_char(t.due_date, 'YYYY-MM-DD') AS due_date,
        t.due_time, t.status, t.linked_event_id, t.recurrence_rule, t.recurrence_until,
        t.recurrence_exceptions, t.parent_task_id, t.recurrence_series_id,
        to_char(t.occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date,
        t.reminder_offsets, t.version, t.created_at, t.updated_at, t.deleted_at,
        ARRAY(
          SELECT DISTINCT assignments.person_id FROM (
            SELECT ta.person_id FROM task_assignees ta WHERE ta.task_id = t.id
            UNION ALL
            SELECT gm.person_id FROM group_members gm
            WHERE gm.group_id = t.assignee_group_id AND gm.accepted_at IS NOT NULL
          ) assignments ORDER BY assignments.person_id
        ) AS assignee_ids
      FROM tasks t
      WHERE t.created_by = ${params.created_by} AND t.client_request_id = ${params.client_request_id}
      LIMIT 1
    `;
    if (!existing) throw new Error('Idempotent task insert could not find the existing task');
    return existing;
  }
  for (const personId of assigneeIds) {
    await sql`
      INSERT INTO task_assignees (task_id, person_id)
      VALUES (${rows[0].id}, ${personId})
      ON CONFLICT (task_id, person_id) DO NOTHING
    `;
  }
  const projectedAssigneeIds = params.assignee_group_id
    ? await sql<{ person_id: string }[]>`
      SELECT person_id FROM group_members WHERE group_id = ${params.assignee_group_id} AND accepted_at IS NOT NULL ORDER BY person_id
    `
    : assigneeIds.map((person_id) => ({ person_id }));
  return { ...rows[0], assignee_group_id: params.assignee_group_id ?? null, assignee_ids: projectedAssigneeIds.map((person) => person.person_id) };
}

export async function createTask(params: {
  client_request_id?: string;
  calendar_id?: string | null;
  assignee_group_id?: string | null;
  created_by: string;
  assigned_to?: string | null;
  assignee_ids?: string[];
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
  recurrence_series_id?: string | null;
  occurrence_due_date?: string | null;
  reminder_offsets?: number[];
}, database?: TaskDatabase): Promise<DbTask> {
  if (database ?? transaction.getStore()) return insertTask(params, (database ?? transaction.getStore())!);
  return getDb().begin((tx) => insertTask(params, tx));
}

export async function updateTaskWithVersionCheck(
  id: string,
  version: number,
  params: {
    calendar_id?: string;
    assigned_to?: string | null;
    assignee_ids?: string[];
    assignee_group_id?: string | null;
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
    recurrence_series_id?: string | null;
    occurrence_due_date?: string | null;
    reminder_offsets?: number[];
  },
  database?: TaskDatabase,
): Promise<DbTask | null> {
  database ??= transaction.getStore();
  if (!database) {
    return getDb().begin((tx) => updateTaskWithVersionCheck(id, version, params, tx));
  }
  const sql = database;
  const assigneeIds = params.assignee_ids === undefined
    ? undefined
    : [...new Set(params.assignee_ids)];
  const rows = await sql<DbTask[]>`
    UPDATE tasks SET
      calendar_id = COALESCE(${params.calendar_id ?? null}::uuid, calendar_id),
      assigned_to = CASE
        WHEN ${params.assignee_group_id !== undefined && params.assignee_group_id !== null}::boolean THEN NULL
        WHEN ${assigneeIds !== undefined}::boolean THEN (SELECT user_id FROM persons WHERE id = ${assigneeIds?.[0] ?? null}::uuid)
        WHEN ${params.assigned_to !== undefined}::boolean THEN ${params.assigned_to ?? null}
        ELSE assigned_to
      END,
      assignee_group_id = CASE WHEN ${params.assignee_group_id !== undefined}::boolean THEN ${params.assignee_group_id ?? null} ELSE assignee_group_id END,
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
      recurrence_series_id = CASE WHEN ${params.recurrence_series_id !== undefined}::boolean THEN ${params.recurrence_series_id ?? null}::uuid ELSE recurrence_series_id END,
      occurrence_due_date = CASE WHEN ${params.occurrence_due_date !== undefined}::boolean THEN ${params.occurrence_due_date ?? null}::date ELSE occurrence_due_date END,
      reminder_offsets = CASE WHEN ${params.reminder_offsets !== undefined}::boolean THEN ${sql.unsafe(intArraySql(params.reminder_offsets ?? []))} ELSE reminder_offsets END,
      version = version + 1,
      updated_at = now()
    WHERE id = ${id} AND version = ${version} AND deleted_at IS NULL
    RETURNING *, to_char(due_date, 'YYYY-MM-DD') AS due_date,
      to_char(occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date
  `;
  if (!rows[0]) return null;
  if (assigneeIds !== undefined) {
    await sql`DELETE FROM task_assignees WHERE task_id = ${id}`;
    for (const personId of assigneeIds) {
      await sql`
        INSERT INTO task_assignees (task_id, person_id)
        VALUES (${id}, ${personId})
      `;
    }
  }
  if (params.assignee_group_id) await sql`DELETE FROM task_assignees WHERE task_id = ${id}`;
  let currentAssigneeIds: string[];
  if (assigneeIds !== undefined) {
    currentAssigneeIds = assigneeIds;
  } else {
    const assignees = await sql<{ person_id: string }[]>`
      SELECT person_id FROM task_assignees
      WHERE task_id = ${id}
      ORDER BY created_at, person_id
    `;
    currentAssigneeIds = assignees.map((assignee) => assignee.person_id);
  }
  const currentGroupId = params.assignee_group_id !== undefined ? params.assignee_group_id : rows[0].assignee_group_id;
  const projectedAssignees = currentGroupId
    ? await sql<{ person_id: string }[]>`
      SELECT person_id FROM group_members WHERE group_id = ${currentGroupId} AND accepted_at IS NOT NULL ORDER BY person_id
    `
    : currentAssigneeIds.map((person_id) => ({ person_id }));
  return { ...rows[0], assignee_group_id: currentGroupId, assignee_ids: projectedAssignees.map((person) => person.person_id) };
}

export async function completeRecurringTask(
  existing: DbTask,
  version: number,
  changes: Parameters<typeof updateTaskWithVersionCheck>[2],
  next: { dueDate: string; rule: string } | null,
): Promise<{ completed: DbTask; next: DbTask | null } | null> {
  const complete = async (sql: TaskDatabase) => {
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
      recurrence_series_id: existing.recurrence_series_id ?? existing.id,
      occurrence_due_date: existing.occurrence_due_date && existing.due_date
        ? new Date(new Date(next.dueDate).getTime() + new Date(existing.occurrence_due_date).getTime() - new Date(existing.due_date).getTime()).toISOString().slice(0, 10)
        : null,
    }, sql);
    await sql`
      INSERT INTO task_subtasks (task_id, created_by, title, position)
      SELECT ${following.id}, created_by, title, position FROM task_subtasks WHERE task_id = ${existing.id}
    `;
    await sql`
      UPDATE tasks SET parent_task_id = ${following.id}, updated_at = now(), version = version + 1
      WHERE parent_task_id = ${existing.id} AND status NOT IN ('done', 'cancelled') AND deleted_at IS NULL
    `;
    return { completed, next: following };
  };
  const active = transaction.getStore();
  return active ? complete(active) : getDb().begin(complete);
}

export async function updateTaskExceptions(id: string, exceptions: Date[]): Promise<void> {
  const sql = taskDb();
  await sql`
    UPDATE tasks SET recurrence_exceptions = ${sql.unsafe(tsArraySql(exceptions))}, updated_at = now()
    WHERE id = ${id}
  `;
}

export async function softDeleteTask(id: string): Promise<void> {
  const sql = taskDb();
  await sql`UPDATE tasks SET deleted_at = now(), updated_at = now() WHERE id = ${id}`;
}

export async function softDeleteTasksFromDate(parentId: string, fromDate: string): Promise<void> {
  const sql = taskDb();
  await sql`
    UPDATE tasks SET deleted_at = now(), updated_at = now()
    WHERE parent_task_id = ${parentId} AND COALESCE(occurrence_due_date, due_date) >= ${fromDate} AND deleted_at IS NULL
  `;
}

export async function reparentTasksFromDate(
  oldParentId: string,
  newParentId: string,
  fromDate: string,
): Promise<void> {
  const sql = taskDb();
  await sql`
    UPDATE tasks
    SET parent_task_id = ${newParentId}, updated_at = now()
    WHERE parent_task_id = ${oldParentId}
      AND COALESCE(occurrence_due_date, due_date) >= ${fromDate}::date
      AND deleted_at IS NULL
  `;
}

export async function findTasksByParent(parentId: string): Promise<DbTask[]> {
  const sql = taskDb();
  return sql<DbTask[]>`
    SELECT
      t.*,
      to_char(t.due_date, 'YYYY-MM-DD') AS due_date,
      to_char(t.occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date,
      ARRAY(
        SELECT DISTINCT assignments.person_id FROM (
          SELECT ta.person_id FROM task_assignees ta WHERE ta.task_id = t.id
          UNION ALL
          SELECT gm.person_id FROM group_members gm
          WHERE gm.group_id = t.assignee_group_id AND gm.accepted_at IS NOT NULL
        ) assignments ORDER BY assignments.person_id
      ) AS assignee_ids
    FROM tasks t
    WHERE t.parent_task_id = ${parentId} AND t.deleted_at IS NULL
    ORDER BY t.due_date ASC
  `;
}

export async function findTasksBySeries(seriesId: string): Promise<DbTask[]> {
  const sql = taskDb();
  return sql<DbTask[]>`
    SELECT t.*, to_char(t.due_date, 'YYYY-MM-DD') AS due_date,
      to_char(t.occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date FROM tasks t
    WHERE (t.recurrence_series_id = ${seriesId}::uuid
      OR (t.recurrence_series_id IS NULL AND t.id = ${seriesId}::uuid))
      AND t.deleted_at IS NULL
    ORDER BY COALESCE(t.occurrence_due_date, t.due_date), t.id
  `;
}

export async function findTasksBySeriesIds(seriesIds: string[]): Promise<DbTask[]> {
  if (seriesIds.length === 0) return [];
  const sql = taskDb();
  const ids = sql.array([...new Set(seriesIds)], 2950);
  return sql<DbTask[]>`
    SELECT t.*, to_char(t.due_date, 'YYYY-MM-DD') AS due_date,
      to_char(t.occurrence_due_date, 'YYYY-MM-DD') AS occurrence_due_date FROM tasks t
    WHERE (t.recurrence_series_id = ANY(${ids})
       OR (t.recurrence_series_id IS NULL AND t.id = ANY(${ids})))
      AND t.deleted_at IS NULL
    ORDER BY t.recurrence_series_id, COALESCE(t.occurrence_due_date, t.due_date), t.id
  `;
}
