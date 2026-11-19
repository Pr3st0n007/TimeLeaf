import type { EventScope } from '@timeleaf/shared';

export interface RecurrenceMutationEvent {
  id: string;
  start_at: string;
  parent_event_id?: string | null;
  occurrence_start?: string | null;
  recurrence_rule?: string | null;
  version: number;
  series_version?: number;
}

export interface EventMutationTarget {
  id: string;
  version: number;
  scope?: EventScope;
  occurrenceStart?: string;
}

export function eventMutationTarget(
  event: RecurrenceMutationEvent,
  scope?: EventScope,
): EventMutationTarget {
  const usesSeries = Boolean(scope && scope !== 'this' && event.parent_event_id);
  return {
    id: usesSeries ? event.parent_event_id! : event.id,
    version: usesSeries ? event.series_version ?? event.version : event.version,
    scope,
    occurrenceStart:
      scope && scope !== 'all'
        ? event.occurrence_start ?? event.start_at
        : undefined,
  };
}

export function eventMutationPath(
  target: EventMutationTarget,
  operation: 'patch' | 'delete' = 'patch',
): string {
  const params = new URLSearchParams();
  if (target.scope) params.set('scope', target.scope);
  if (target.occurrenceStart) params.set('occurrence_start', target.occurrenceStart);
  if (operation === 'delete') params.set('version', String(target.version));
  const query = params.toString();
  return `/api/v1/events/${target.id}${query ? `?${query}` : ''}`;
}

function comparableValue(value: unknown): unknown {
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T/.test(value)) {
    const time = Date.parse(value);
    if (!Number.isNaN(time)) return time;
  }
  if (Array.isArray(value)) return value.map(comparableValue);
  return value;
}

export function changedEventValues(
  desired: Record<string, unknown>,
  original: Record<string, unknown>,
): { changes: Record<string, unknown>; baseValues: Record<string, unknown> } {
  const changes: Record<string, unknown> = {};
  const baseValues: Record<string, unknown> = {};
  for (const [field, value] of Object.entries(desired)) {
    if (!Object.prototype.hasOwnProperty.call(original, field)) continue;
    if (JSON.stringify(comparableValue(value)) === JSON.stringify(comparableValue(original[field]))) {
      continue;
    }
    changes[field] = value;
    baseValues[field] = original[field];
  }
  return { changes, baseValues };
}

export function conflictRetryBaseValues(
  changes: Record<string, unknown>,
  originalBaseValues: Record<string, unknown>,
  currentServerState: Record<string, unknown>,
): Record<string, unknown> {
  const baseValues: Record<string, unknown> = {};
  for (const field of Object.keys(changes)) {
    baseValues[field] = Object.prototype.hasOwnProperty.call(currentServerState, field)
      ? currentServerState[field]
      : originalBaseValues[field];
  }
  return baseValues;
}
