import { RRule } from 'rrule';
import { AppError, ErrorCodes, ConflictError } from '@timeleaf/shared';
import * as repo from './tasks.repo.js';
import { findCalendarById, findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';
import { scheduleTaskReminders, cancelTaskReminders } from '../notifications/task-reminders.js';
import { getDb } from '../db/index.js';
import { listCalendarInviteeIds } from '../events/events.repo.js';
import { listEventInvitees } from '../events/events.service.js';

function parseRuleWithDtstart(ruleString: string, dtstart: Date): RRule {
  const opts = RRule.parseString(ruleString);
  return new RRule({ ...opts, dtstart: opts.dtstart ?? dtstart });
}

export function nextTaskOccurrence(
  ruleString: string,
  dueDate: string,
  until: Date | null,
  occurrenceDate: string,
  _now: Date = new Date(),
  exceptions: Date[] = [],
): { dueDate: string; rule: string } | null {
  const rule = parseRuleWithDtstart(ruleString, new Date(dueDate));
  const cutoff = new Date(occurrenceDate);
  const excluded = new Set(exceptions.map((exception) => new Date(exception).getTime()));
  let next = rule.after(cutoff, false);
  while (next && excluded.has(next.getTime())) next = rule.after(next, false);
  if (!next || (until && next > until)) return null;
  return { dueDate: next.toISOString().slice(0, 10), rule: rule.toString() };
}

// Compare original schedule positions, not the editable displayed dates of overrides.
export function firstUnfinishedOccurrence(tasks: repo.DbTask[]): { id: string; date: string } | null {
  if (tasks.some((task) => task.parent_task_id && !task.recurrence_rule && !task.occurrence_due_date &&
      task.status !== 'done' && task.status !== 'cancelled')) return null;
  const candidates: { id: string; date: string; order: number }[] = [];
  const orderOffset = (task: repo.DbTask): number => task.recurrence_rule && task.occurrence_due_date && task.due_date
    ? new Date(task.occurrence_due_date).getTime() - new Date(task.due_date).getTime() : 0;
  for (const task of tasks) {
    if (task.status === 'done' || task.status === 'cancelled') continue;
    let date = task.occurrence_due_date ?? task.due_date;
    if (!date) continue;
    if (task.recurrence_rule) {
      if (!task.due_date) return null;
      let rule: RRule;
      try { rule = parseRuleWithDtstart(task.recurrence_rule, new Date(task.due_date)); }
      catch { continue; } // Legacy malformed rules remain visible but cannot be completed.
      const excluded = new Set((task.recurrence_exceptions ?? []).map((d) => new Date(d).toISOString().slice(0, 10)));
      let first = rule.after(new Date(task.due_date), true);
      while (first && excluded.has(first.toISOString().slice(0, 10))) first = rule.after(first, false);
      if (!first || (task.recurrence_until && first > new Date(task.recurrence_until))) continue;
      date = first.toISOString().slice(0, 10);
    }
    const parent = task.parent_task_id ? tasks.find((t) => t.id === task.parent_task_id) : undefined;
    candidates.push({ id: task.id, date,
      order: new Date(date).getTime() + orderOffset(task.recurrence_rule ? task : parent ?? task) });
  }
  const first = candidates.sort((a, b) => a.order - b.order || a.id.localeCompare(b.id))[0];
  return first ? { id: first.id, date: first.date } : null;
}

async function taskMetadata(tasks: repo.DbTask[], expanded = false): Promise<repo.DbTask[]> {
  const series = new Map<string, { id: string; date: string } | null>();
  const seriesIds = [...new Set(tasks.map((task) =>
    task.recurrence_series_id ?? (task.recurrence_rule ? task.id : null)).filter((id): id is string => id !== null))];
  const familyTasks = await repo.findTasksBySeriesIds(seriesIds);
  const grouped = new Map<string, repo.DbTask[]>();
  for (const task of familyTasks) {
    const id = task.recurrence_series_id ?? task.id;
    const family = grouped.get(id) ?? [];
    family.push(task);
    grouped.set(id, family);
  }
  for (const task of tasks) {
    const seriesId = task.recurrence_series_id ?? (task.recurrence_rule ? task.id : null);
    if (seriesId && !series.has(seriesId)) {
      series.set(seriesId, firstUnfinishedOccurrence(grouped.get(seriesId) ?? []));
    }
  }
  return tasks.map((task) => {
    const seriesId = task.recurrence_series_id ?? (task.recurrence_rule ? task.id : null);
    const ownFirst = task.recurrence_rule && !expanded ? firstUnfinishedOccurrence([task]) : null;
    const occurrence = task.recurrence_rule ? (ownFirst?.date ?? task.due_date) : task.occurrence_due_date ?? task.due_date;
    const first = seriesId ? series.get(seriesId) : null;
    const orderingAnchor = task.recurrence_rule && task.occurrence_due_date && task.due_date
      ? new Date(new Date(task.occurrence_due_date).getTime() + new Date(occurrence!).getTime() - new Date(task.due_date).getTime()).toISOString().slice(0, 10)
      : null;
    return { ...task, occurrence_due_date: occurrence,
      series_order_date: expanded ? task.series_order_date ?? null : orderingAnchor,
      ...(ownFirst ? { due_date: ownFirst.date,
        recurrence_rule: parseRuleWithDtstart(task.recurrence_rule!, new Date(task.due_date!)).toString() } : {}),
      can_complete: task.status !== 'done' && task.status !== 'cancelled' &&
        (!seriesId || (first?.id === task.id && first.date === occurrence)) };
  });
}

function filterTasksByDue(tasks: repo.DbTask[], due?: string): repo.DbTask[] {
  if (!due) return tasks;
  const today = new Date().toISOString().slice(0, 10);
  const weekEnd = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
  return tasks.filter((task) => {
    if (!task.due_date) return false;
    if (due === 'today') return task.due_date === today;
    if (due === 'week') return task.due_date >= today && task.due_date <= weekEnd;
    return due === 'overdue' && task.due_date < today && task.status !== 'done' && task.status !== 'cancelled';
  });
}

export async function listTasks(userId: string, query: {
  status?: string;
  assignee?: string;
  calendar_id?: string;
  due?: string;
  due_from?: string;
  due_to?: string;
}) {
  const tasks = await repo.listTasks({
    userId,
    status: query.status,
    assignee: query.assignee,
    calendarId: query.calendar_id,
    due: query.due,
    dueFrom: query.due_from,
    dueTo: query.due_to,
  });

  // If a date range is provided, expand recurring tasks into virtual occurrences.
  if (!query.due_from || !query.due_to) {
    return filterTasksByDue(await taskMetadata(tasks), query.due);
  }

  const rangeStart = new Date(query.due_from);
  const rangeEnd = new Date(query.due_to);
  // Build set of parent ids that have overrides in this result set so we can
  // skip expanded occurrences that are already overridden by a concrete task.
  const overridesByParent = new Map<string, Set<number>>();
  for (const task of tasks) {
    if (task.parent_task_id && (task.occurrence_due_date ?? task.due_date)) {
      let set = overridesByParent.get(task.parent_task_id);
      if (!set) { set = new Set(); overridesByParent.set(task.parent_task_id, set); }
      set.add(new Date((task.occurrence_due_date ?? task.due_date)!).getTime());
    }
  }

  const expanded: repo.DbTask[] = [];
  for (const task of tasks) {
    if (!task.recurrence_rule || !task.due_date) {
      // Non-recurring or no due date — include as-is if in range or no range filter.
      if (!task.due_date || (new Date(task.due_date) >= rangeStart && new Date(task.due_date) <= rangeEnd)) expanded.push(task);
      continue;
    }
    try {
      const dtstart = new Date(task.due_date);
      const rule = parseRuleWithDtstart(task.recurrence_rule, dtstart);
      const until = task.recurrence_until ?? rangeEnd;
      const occurrenceStart = dtstart > rangeStart ? dtstart : rangeStart;
      const occurrences = rule.between(occurrenceStart, until < rangeEnd ? until : rangeEnd, true);
      const overrides = overridesByParent.get(task.id);
      const exceptions = new Set<number>(
        (task.recurrence_exceptions ?? []).map((d) => new Date(d).getTime()),
      );
      for (const occ of occurrences) {
        const occMs = occ.getTime();
        if (overrides && overrides.has(occMs)) continue;
        if (exceptions.has(occMs)) continue;
        const occDateStr = occ.toISOString().split('T')[0];
        expanded.push({ ...task, due_date: occDateStr, occurrence_due_date: occDateStr,
          series_order_date: task.occurrence_due_date && task.due_date
            ? new Date(new Date(task.occurrence_due_date).getTime() + occMs - new Date(task.due_date).getTime()).toISOString().slice(0, 10) : null });
      }
    } catch {
      expanded.push(task);
    }
  }
  return filterTasksByDue(await taskMetadata(expanded, true), query.due);
}

export async function getTask(id: string, userId: string) {
  const task = await repo.findTaskById(id);
  if (!task) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Task not found', 404);
  const member = await findMemberByCalendarAndUser(task.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  return (await taskMetadata([task]))[0];
}

async function validateAssignees(calendarId: string, userId: string, assigneeIds: string[]) {
  if (assigneeIds.length === 0) return;
  const inviteablePersonIds = new Set(await listCalendarInviteeIds(calendarId));
  if (assigneeIds.some((assigneeId) => !inviteablePersonIds.has(assigneeId))) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Assignees must be inviteable people on this calendar', 403);
  }
}

export async function createTask(userId: string, params: {
  client_request_id?: string;
  calendar_id?: string | null;
  assignee_group_id?: string | null;
  assigned_to?: string | null;
  assignee_ids?: string[];
  title: string;
  description?: string | null;
  priority?: string;
  due_date?: string | null;
  due_time?: string | null;
  linked_event_id?: string | null;
  recurrence_rule?: string | null;
  recurrence_until?: string | null;
  recurrence_exceptions?: string[];
  parent_task_id?: string | null;
  reminder_offsets?: number[];
}) {
  if (params.parent_task_id) throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Use scoped edits to create recurring overrides', 400);
  if (params.recurrence_rule) {
    if (!params.due_date) throw new AppError(ErrorCodes.VALIDATION_ERROR, 'A recurring task needs a due date', 400);
    try { parseRuleWithDtstart(params.recurrence_rule, new Date(params.due_date)); }
    catch { throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Invalid task recurrence rule', 400); }
  }
  const sql = getDb();
  const [userDefaults] = await sql<{ default_task_calendar_id: string | null }[]>`
    SELECT default_task_calendar_id FROM users WHERE id = ${userId}
  `;
  const calendarId = params.calendar_id ?? userDefaults?.default_task_calendar_id;
  if (!calendarId) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Default task calendar not found', 404);
  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  const calendar = await findCalendarById(calendarId);
  if (!calendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  const explicitAssignment = params.assignee_group_id !== undefined || params.assignee_ids !== undefined || params.assigned_to !== undefined;
  const assigneeGroupId = params.assignee_group_id ?? null;
  let assigneeIds = [...new Set(params.assignee_ids ?? (params.assigned_to ? [params.assigned_to] : []))];
  if (!explicitAssignment) {
    switch (calendar.default_task_assignment) {
      case 'creator':
        assigneeIds = (await listEventInvitees(calendarId, userId)).filter((person) => person.user_id === userId).map((person) => person.id);
        break;
      case 'all':
        assigneeIds = (await listEventInvitees(calendarId, userId)).map((person) => person.id);
        break;
    }
  }
  if (assigneeGroupId && assigneeGroupId !== calendar.group_id) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Assignee group must match the calendar group', 400);
  }
  if (assigneeGroupId && assigneeIds.length > 0) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Choose a group or individual assignees', 400);
  }
  if (assigneeGroupId) assigneeIds = [];
  await validateAssignees(calendarId, userId, assigneeIds);
  const task = await repo.createTask({
    ...params,
    calendar_id: calendarId,
    assignee_group_id: assigneeGroupId,
    created_by: userId,
    assigned_to: null,
    assignee_ids: assigneeIds,
  });
  if (!task.deleted_at && task.due_date && task.reminder_offsets && task.reminder_offsets.length > 0) {
    await scheduleTaskReminders(task, userId);
  }
  return task;
}

export async function updateTask(
  id: string, userId: string, version: number, params: Record<string, unknown>,
  scope: string = 'all', occurrenceDueDate?: string,
): Promise<repo.DbTask & { next_task?: repo.DbTask | null }> {
  const task = await repo.findTaskById(id);
  return repo.withTaskMutation(task?.recurrence_series_id ?? id, async () => {
    const updated = await updateTaskInTransaction(id, userId, version, params, scope, occurrenceDueDate);
    return { ...(await taskMetadata([updated]))[0],
      ...('next_task' in updated ? { next_task: updated.next_task ? (await taskMetadata([updated.next_task]))[0] : null } : {}) };
  });
}

async function updateTaskInTransaction(
  id: string,
  userId: string,
  version: number,
  params: Record<string, unknown>,
  scope: string = "all",
  occurrenceDueDate?: string,
): Promise<repo.DbTask & { next_task?: repo.DbTask | null }> {
  const existing = await repo.findTaskById(id);
  if (!existing) {
    const deleted = await repo.findTaskById(id, true);
    if (deleted?.deleted_at) {
      const member = await findMemberByCalendarAndUser(deleted.calendar_id, userId);
      if (!member?.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, "Access denied", 403);
      throw new ConflictError("Task was deleted", {
        your_changes: params,
        current_server_state: { ...deleted, deleted: true },
      });
    }
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, "Task not found", 404);
  }

  const member = await findMemberByCalendarAndUser(existing.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, "Access denied", 403);

  if (params.recurrence_rule) {
    const due = params.due_date ?? existing.due_date;
    if (!due) throw new AppError(ErrorCodes.VALIDATION_ERROR, 'A recurring task needs a due date', 400);
    try { parseRuleWithDtstart(params.recurrence_rule as string, new Date(due as string)); }
    catch { throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Invalid task recurrence rule', 400); }
  }
  const projectedRule = params.recurrence_rule === undefined ? existing.recurrence_rule : params.recurrence_rule;
  if (projectedRule && params.due_date === null && scope === 'all' && params.status !== 'done') {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'A recurring task needs a due date', 400);
  }
  if (existing.version !== version) {
    throw new ConflictError('Version conflict', {
      your_changes: params, current_server_state: existing as unknown as Record<string, unknown>,
    });
  }
  // A client cannot detach an override from its series or complete a preview via
  // a scoped edit, calendar move, changed due date, or recurrence removal.
  if (params.parent_task_id !== undefined && params.parent_task_id !== existing.parent_task_id) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Task series identity cannot be changed', 400);
  }
  if (existing.parent_task_id && params.recurrence_rule) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'An occurrence override cannot become a recurring series', 400);
  }
  const seriesId = existing.recurrence_series_id ?? (existing.recurrence_rule ? existing.id : null);
  if (seriesId && params.status === 'done' && existing.status !== 'done') {
    const first = firstUnfinishedOccurrence(await repo.findTasksBySeries(seriesId));
    const requested = occurrenceDueDate ?? (existing.recurrence_rule ? first?.date : existing.occurrence_due_date ?? existing.due_date);
    if (!first || first.id !== existing.id || first.date !== requested) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Only the earliest unfinished occurrence can be completed', 400);
    }
    if (existing.recurrence_rule &&
      ((params.due_date !== undefined && params.due_date !== requested) ||
       (params.recurrence_rule !== undefined && (params.recurrence_rule === null ||
         parseRuleWithDtstart(params.recurrence_rule as string, new Date(existing.due_date!)).toString() !==
         parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.due_date!)).toString())))) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Edit the schedule separately before completing an occurrence', 400);
    }
  }

  if (existing.parent_task_id && scope !== 'this' && params.status !== 'done') {
    let parent = await repo.findTaskById(existing.parent_task_id);
    if (parent?.recurrence_rule) {
      const selectedDate = occurrenceDueDate ?? existing.occurrence_due_date ?? existing.due_date ?? undefined;
      const masterChanges = { ...params };
      // Override forms round-trip null recurrence fields and their own parent ID;
      // none of those should detach or remove the parent series.
      delete masterChanges.parent_task_id;
      delete masterChanges.recurrence_rule;
      delete masterChanges.recurrence_until;
      delete masterChanges.recurrence_exceptions;
      if (masterChanges.due_date === existing.due_date) {
        delete masterChanges.due_date;
      } else if (typeof masterChanges.due_date === 'string' && existing.due_date && selectedDate) {
        const dateDelta = new Date(masterChanges.due_date).getTime() - new Date(existing.due_date).getTime();
        masterChanges.due_date = new Date(new Date(selectedDate).getTime() + dateDelta).toISOString().slice(0, 10);
      }
      if (scope === 'this_and_future') {
        if (parent.due_date && selectedDate && selectedDate < parent.due_date) {
          if (typeof params.due_date === 'string' && existing.due_date) {
            const dateDelta = new Date(params.due_date).getTime() - new Date(existing.due_date).getTime();
            masterChanges.due_date = new Date(new Date(parent.due_date).getTime() + dateDelta).toISOString().slice(0, 10);
          }
          await repo.softDeleteTask(existing.id);
          await cancelTaskReminders(existing.id);
          return updateTaskInTransaction(parent.id, userId, parent.version, masterChanges, 'all');
        }
        const reopened = await repo.updateTaskWithVersionCheck(parent.id, parent.version, {
          recurrence_exceptions: parent.recurrence_exceptions.filter((d) =>
            new Date(d).toISOString().slice(0, 10) !== selectedDate).map((d) => new Date(d).toISOString()),
        });
        if (!reopened) throw new ConflictError('Version conflict', {
          your_changes: params, current_server_state: parent as unknown as Record<string, unknown>,
        });
        parent = reopened;
        await repo.softDeleteTask(existing.id);
        await cancelTaskReminders(existing.id);
      }
      return updateTaskInTransaction(parent.id, userId, parent.version, masterChanges, scope, selectedDate);
    }
  }
  const calendarId = typeof params.calendar_id === 'string' ? params.calendar_id : existing.calendar_id;
  if (calendarId !== existing.calendar_id) {
    const targetMember = await findMemberByCalendarAndUser(calendarId, userId);
    if (!targetMember?.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of the target calendar', 403);
    if (existing.recurrence_rule && scope !== 'all') {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Changing the calendar is only supported for the entire series', 400);
    }
  }
  const assignmentWasProvided = params.assignee_ids !== undefined || params.assigned_to !== undefined || params.assignee_group_id !== undefined;
  const projectedAssigneeIds = [...new Set(
    params.assignee_ids !== undefined
      ? params.assignee_ids as string[]
      : params.assigned_to !== undefined
        ? params.assigned_to ? [params.assigned_to as string] : []
        : existing.assignee_ids,
  )];
  const calendar = await findCalendarById(calendarId);
  if (!calendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  const assigneeGroupId = params.assignee_group_id !== undefined
    ? params.assignee_group_id as string | null
    : params.assignee_ids !== undefined || params.assigned_to !== undefined
      ? null
      : existing.assignee_group_id;
  const assigneeIds = assigneeGroupId ? [] : projectedAssigneeIds;
  if (assigneeGroupId && assigneeGroupId !== calendar.group_id) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Assignee group must match the calendar group', 400);
  }
  if (assigneeGroupId && assigneeIds.length > 0) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Choose a group or individual assignees', 400);
  }
  if (!assigneeGroupId) await validateAssignees(calendarId, userId, assigneeIds);

  const completingSeries = Boolean(existing.recurrence_rule && params.status === 'done' && existing.status !== 'done');
  if (existing.recurrence_rule && scope !== "all" && !completingSeries) {
    const originalDueDate = occurrenceDueDate ?? (params.due_date as string | undefined) ?? existing.due_date;
    if (!originalDueDate) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, "occurrence_due_date is required for scoped recurring task edits", 400);
    }
    const occurrenceDate = new Date(originalDueDate);
    if (Number.isNaN(occurrenceDate.getTime())) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, "occurrence_due_date must be a valid date", 400);
    }

    const rule = parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.due_date!));
    const scheduled = rule.after(occurrenceDate, true);
    if (!scheduled || scheduled.getTime() !== occurrenceDate.getTime() ||
        occurrenceDate < new Date(existing.due_date!) ||
        (existing.recurrence_until && occurrenceDate > existing.recurrence_until) ||
        existing.recurrence_exceptions.some((d) => new Date(d).getTime() === occurrenceDate.getTime())) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Not an unfinished occurrence of this series', 400);
    }

    if (scope === "this") {
      const occurrenceExists = (existing.recurrence_exceptions ?? []).some(
        (exception) => new Date(exception).getTime() === occurrenceDate.getTime(),
      );
      const exceptions = occurrenceExists
        ? existing.recurrence_exceptions ?? []
        : [...(existing.recurrence_exceptions ?? []), occurrenceDate];
      const master = await repo.updateTaskWithVersionCheck(existing.id, version, {
        recurrence_exceptions: exceptions.map((exception) => new Date(exception).toISOString()),
      });
      if (!master) {
        const current = await repo.findTaskById(id);
        throw new ConflictError("Version conflict", {
          your_changes: params,
          current_server_state: current as unknown as Record<string, unknown>,
        });
      }
      const overrideTask = await repo.createTask({
        calendar_id: existing.calendar_id,
        created_by: existing.created_by,
        assignee_group_id: assigneeGroupId,
        assigned_to: null,
        assignee_ids: assigneeIds,
        title: (params.title as string | undefined) ?? existing.title,
        description: (params.description as string | null | undefined) ?? existing.description,
        priority: (params.priority as string | undefined) ?? existing.priority,
        due_date: (params.due_date as string | null | undefined) ?? originalDueDate,
        due_time: (params.due_time as string | null | undefined) ?? existing.due_time,
        status: (params.status as string | undefined) ?? existing.status,
        linked_event_id: existing.linked_event_id,
        parent_task_id: existing.id,
        recurrence_series_id: seriesId,
        occurrence_due_date: originalDueDate,
        reminder_offsets: (params.reminder_offsets as number[] | undefined) ?? existing.reminder_offsets,
      });
      if (overrideTask.due_date && overrideTask.reminder_offsets.length > 0) {
        await scheduleTaskReminders(overrideTask, userId);
      }
      return overrideTask;
    }

    if (scope === "this_and_future") {
      const cutDate = new Date(occurrenceDate);
      cutDate.setUTCDate(cutDate.getUTCDate() - 1);
      const previousExceptions: string[] = [];
      const futureExceptions: string[] = [];
      for (const exception of existing.recurrence_exceptions ?? []) {
        const iso = new Date(exception).toISOString();
        if (new Date(exception).getTime() < occurrenceDate.getTime()) previousExceptions.push(iso);
        else futureExceptions.push(iso);
      }
      const master = await repo.updateTaskWithVersionCheck(existing.id, version, {
        recurrence_until: cutDate.toISOString(),
        recurrence_exceptions: previousExceptions,
      });
      if (!master) {
        const current = await repo.findTaskById(id);
        throw new ConflictError("Version conflict", {
          your_changes: params,
          current_server_state: current as unknown as Record<string, unknown>,
        });
      }
      const scheduleDelta = params.due_date ? new Date(params.due_date as string).getTime() - occurrenceDate.getTime() : 0;
      const inheritedOffset = existing.occurrence_due_date && existing.due_date
        ? new Date(existing.occurrence_due_date).getTime() - new Date(existing.due_date).getTime() : 0;
      const splitRule = parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.due_date!));
      const preservedRule = new RRule({ ...splitRule.origOptions,
        dtstart: new Date(splitRule.options.dtstart.getTime() + scheduleDelta) }).toString();
      const newMaster = await repo.createTask({
        calendar_id: existing.calendar_id,
        created_by: existing.created_by,
        assignee_group_id: assigneeGroupId,
        assigned_to: null,
        assignee_ids: assigneeIds,
        title: (params.title as string | undefined) ?? existing.title,
        description: (params.description as string | null | undefined) ?? existing.description,
        priority: (params.priority as string | undefined) ?? existing.priority,
        due_date: (params.due_date as string | null | undefined) ?? originalDueDate,
        due_time: (params.due_time as string | null | undefined) ?? existing.due_time,
        status: (params.status as string | undefined) ?? existing.status,
        linked_event_id: existing.linked_event_id,
        recurrence_series_id: seriesId,
        occurrence_due_date: new Date(occurrenceDate.getTime() + inheritedOffset).toISOString().slice(0, 10),
        recurrence_rule: params.recurrence_rule !== undefined && (params.recurrence_rule === null ||
          parseRuleWithDtstart(params.recurrence_rule as string, new Date(existing.due_date!)).toString() !==
          parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.due_date!)).toString())
          ? params.recurrence_rule as string | null
          : preservedRule,
        recurrence_until: params.recurrence_until !== undefined
          ? params.recurrence_until as string | null
          : existing.recurrence_until ? existing.recurrence_until.toISOString() : null,
        recurrence_exceptions: futureExceptions,
        reminder_offsets: (params.reminder_offsets as number[] | undefined) ?? existing.reminder_offsets,
      });
      await repo.reparentTasksFromDate(existing.id, newMaster.id, originalDueDate);
      if (newMaster.due_date && newMaster.reminder_offsets.length > 0) {
        await scheduleTaskReminders(newMaster, userId);
      }
      return newMaster;
    }
  }

  if (existing.recurrence_rule && scope === 'all' && occurrenceDueDate &&
      params.due_date && existing.due_date && params.status !== 'done') {
    const delta = new Date(params.due_date as string).getTime() - new Date(occurrenceDueDate).getTime();
    params = { ...params, due_date: new Date(new Date(existing.due_date).getTime() + delta).toISOString().slice(0, 10) };
    if (delta !== 0 && params.recurrence_rule !== null && (!params.recurrence_rule ||
        parseRuleWithDtstart(params.recurrence_rule as string, new Date(existing.due_date)).toString() ===
        parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.due_date)).toString())) {
      const rule = parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.due_date));
      params.recurrence_rule = new RRule({ ...rule.origOptions, dtstart: new Date(rule.options.dtstart.getTime() + delta) }).toString();
    }
  }
  const updateParams: Parameters<typeof repo.updateTaskWithVersionCheck>[2] = {};
  // PATCH can turn an ordinary task into a series. Persist its identity before
  // completion rotates the master ID or scoped edits create related segments.
  if (projectedRule && !existing.recurrence_series_id) updateParams.recurrence_series_id = existing.id;
  if (!projectedRule && params.due_date === null && scope === 'all') updateParams.recurrence_series_id = null;
  if (calendarId !== existing.calendar_id) updateParams.calendar_id = calendarId;
  if (assignmentWasProvided) {
    updateParams.assignee_ids = assigneeIds;
    updateParams.assignee_group_id = assigneeGroupId;
  }
  if (params.title !== undefined) updateParams.title = params.title as string;
  if (params.description !== undefined) updateParams.description = params.description as string | null;
  if (params.priority !== undefined) updateParams.priority = params.priority as string;
  if (params.due_date !== undefined) updateParams.due_date = params.due_date as string | null;
  if (params.due_time !== undefined) updateParams.due_time = params.due_time as string | null;
  if (params.status !== undefined) updateParams.status = params.status as string;
  if (params.linked_event_id !== undefined) updateParams.linked_event_id = params.linked_event_id as string | null;
  if (params.recurrence_rule !== undefined) updateParams.recurrence_rule = params.recurrence_rule as string | null;
  if (params.recurrence_until !== undefined) updateParams.recurrence_until = params.recurrence_until as string | null;
  if (params.recurrence_exceptions !== undefined) updateParams.recurrence_exceptions = params.recurrence_exceptions as string[];
  if (params.parent_task_id !== undefined) updateParams.parent_task_id = params.parent_task_id as string | null;
  if (params.reminder_offsets !== undefined) updateParams.reminder_offsets = params.reminder_offsets as number[];

  if (completingSeries) {
    const first = firstUnfinishedOccurrence([existing]);
    const occurrenceDate = occurrenceDueDate ?? first?.date;
    if (!occurrenceDate || Number.isNaN(new Date(occurrenceDate).getTime())) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'A recurring task needs a valid due date', 400);
    }
    let next: ReturnType<typeof nextTaskOccurrence>;
    try {
      next = nextTaskOccurrence(existing.recurrence_rule!, existing.due_date!, existing.recurrence_until, occurrenceDate, new Date(), existing.recurrence_exceptions);
    } catch {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Invalid task recurrence rule', 400);
    }
    const result = await repo.completeRecurringTask(existing, version, { ...updateParams, due_date: occurrenceDate }, next);
    if (!result) {
      throw new ConflictError('Version conflict', {
        your_changes: params,
        current_server_state: await repo.findTaskById(id) as unknown as Record<string, unknown>,
      });
    }
    await cancelTaskReminders(id);
    if (result.next && result.next.reminder_offsets.length > 0) {
      await scheduleTaskReminders(result.next, userId);
    }
    return { ...result.completed, next_task: result.next };
  }

  const updated = await repo.updateTaskWithVersionCheck(id, version, updateParams);
  if (!updated) {
    const current = await repo.findTaskById(id);
    throw new ConflictError("Version conflict", {
      your_changes: params,
      current_server_state: current as unknown as Record<string, unknown>,
    });
  }
  if (updated.due_date && updated.reminder_offsets.length > 0) {
    await scheduleTaskReminders(updated, userId);
  } else {
    await cancelTaskReminders(id);
  }
  return updated;
}

export async function deleteTask(
  id: string, userId: string, scope: string = 'all', occurrenceDueDate?: string, version?: number,
) {
  const initial = await repo.findTaskById(id);
  return repo.withTaskMutation(initial?.recurrence_series_id ?? id, () =>
    deleteTaskInTransaction(id, userId, scope, occurrenceDueDate, version));
}

async function deleteTaskInTransaction(
  id: string, userId: string, scope: string, occurrenceDueDate?: string, version?: number,
): Promise<repo.DbTask> {
  const task = await repo.findTaskById(id);
  if (!task) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Task not found', 404);
  const authorize = async (row: repo.DbTask) => {
    const member = await findMemberByCalendarAndUser(row.calendar_id, userId);
    if (!member?.accepted_at || (row.created_by !== userId && member.role !== 'owner')) {
      throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
    }
  };
  await authorize(task);
  if (version !== undefined && version !== task.version) {
    throw new ConflictError('Version conflict', {
      your_changes: { scope, occurrence_due_date: occurrenceDueDate },
      current_server_state: task as unknown as Record<string, unknown>,
    });
  }

  const seriesId = task.recurrence_series_id ?? task.parent_task_id ??
    (task.recurrence_rule ? task.id : null);
  const seriesTasks = seriesId ? await repo.findTasksBySeries(seriesId) : [task];
  const remove = async (row: repo.DbTask) => {
    await authorize(row);
    await repo.softDeleteTask(row.id);
    await cancelTaskReminders(row.id);
  };

  if (scope === 'all') {
    for (const row of seriesTasks) await remove(row);
    return task;
  }

  const selectedDate = occurrenceDueDate ?? (task.recurrence_rule
    ? undefined
    : task.occurrence_due_date ?? task.due_date ?? undefined);
  if (!selectedDate) throw new AppError(ErrorCodes.VALIDATION_ERROR, 'occurrence_due_date is required', 400);
  const selected = new Date(selectedDate);
  if (Number.isNaN(selected.getTime())) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'occurrence_due_date must be a valid date', 400);
  }
  const selectedOverride = !task.recurrence_rule && task.occurrence_due_date != null;
  let targetMaster = task;
  if (selectedOverride && task.parent_task_id) {
    targetMaster = (await repo.findTaskById(task.parent_task_id)) ?? task;
  }
  if (targetMaster.recurrence_rule && targetMaster.due_date && !selectedOverride) {
    const rule = parseRuleWithDtstart(targetMaster.recurrence_rule, new Date(targetMaster.due_date));
    const scheduled = rule.after(selected, true);
    if (!scheduled || scheduled.getTime() !== selected.getTime() || selected < new Date(targetMaster.due_date) ||
        (targetMaster.recurrence_until && selected > targetMaster.recurrence_until)) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Not an occurrence of this series', 400);
    }
  }

  if (scope === 'this') {
    if (!task.recurrence_rule) {
      await remove(task);
      return task;
    }
    const first = firstUnfinishedOccurrence([task]);
    const updated = await repo.updateTaskWithVersionCheck(task.id, task.version, {
      recurrence_exceptions: [...task.recurrence_exceptions.map((d) => new Date(d).toISOString()), selected.toISOString()],
    });
    if (!updated) {
      throw new ConflictError('Version conflict', {
        your_changes: { scope, occurrence_due_date: selectedDate },
        current_server_state: await repo.findTaskById(task.id) as unknown as Record<string, unknown>,
      });
    }
    for (const row of seriesTasks) {
      if (!row.recurrence_rule && row.occurrence_due_date === selectedDate) await remove(row);
    }
    if (first?.id === task.id && first.date === selectedDate) {
      const remaining = seriesId ? await repo.findTasksBySeries(seriesId) : [updated];
      const next = firstUnfinishedOccurrence(remaining);
      if (!firstUnfinishedOccurrence([updated])) {
        await remove(updated);
      } else if (next?.id === updated.id && updated.reminder_offsets.length > 0) {
        await scheduleTaskReminders({ ...updated, due_date: next.date }, userId);
      } else {
        await cancelTaskReminders(updated.id);
      }
    }
    return task;
  }

  const targetOffset = targetMaster.occurrence_due_date && targetMaster.due_date
    ? new Date(targetMaster.occurrence_due_date).getTime() - new Date(targetMaster.due_date).getTime()
    : 0;
  const cutoffOrder = selectedOverride
    ? task.occurrence_due_date!
    : new Date(selected.getTime() + targetOffset).toISOString().slice(0, 10);
  for (const row of seriesTasks) {
    if (row.status === 'done' || row.status === 'cancelled') continue;
    if (!row.recurrence_rule) {
      const orderDate = row.occurrence_due_date ?? row.due_date;
      if (orderDate && orderDate >= cutoffOrder) await remove(row);
      continue;
    }
    const startOrder = row.occurrence_due_date ?? row.due_date;
    if (!startOrder || startOrder >= cutoffOrder || row.id === task.id && selectedOverride) {
      await remove(row);
      continue;
    }
    if (row.id === targetMaster.id && row.due_date) {
      const displayCutoff = new Date(new Date(cutoffOrder).getTime() - targetOffset).toISOString().slice(0, 10);
      if (displayCutoff <= row.due_date) {
        await remove(row);
      } else {
        await authorize(row);
        const until = new Date(`${displayCutoff}T00:00:00.000Z`);
        until.setUTCDate(until.getUTCDate() - 1);
        const updated = await repo.updateTaskWithVersionCheck(row.id, row.version, {
          recurrence_until: until.toISOString(),
        });
        if (!updated) {
          throw new ConflictError('Version conflict', {
            your_changes: { scope, occurrence_due_date: selectedDate },
            current_server_state: await repo.findTaskById(row.id) as unknown as Record<string, unknown>,
          });
        }
      }
    }
  }
  return task;
}
