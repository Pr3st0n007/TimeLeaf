'use client';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { X } from 'lucide-react';
import { getApiClient, resolveApiBaseUrl } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { REMINDER_OFFSETS, type ApiResponse, type ConflictDetails, type EventAttendee, type EventAttachment, type EventScope, type Person, type ReminderRule } from "@timeleaf/shared";
import { ConflictDialog } from "@/components/ConflictDialog";
import { RecurrenceScopeDialog } from './RecurrenceScopeDialog';
import { SeriesEditorDialog } from './SeriesEditorDialog';
import {
  getPreviewKind,
  TEXT_PREVIEW_MAX_BYTES,
  type PreviewKind,
} from './attachmentPreview';

async function downloadAttachment(
  eventId: string,
  attachmentId: string,
  token?: string | null,
): Promise<Response> {
  const url = `${resolveApiBaseUrl()}/api/v1/events/${eventId}/attachments/${attachmentId}/download`;
  return fetch(url, {
    method: 'GET',
    credentials: 'include',
    headers: token ? { Authorization: `Bearer ${token}` } : undefined,
  });
}

/**
 * Fetch an attachment as a Blob using the current access token. Used for
 * in-app previews (e.g. PDF viewer) where an <iframe> cannot send the
 * Authorization header itself.
 *
 * On a 401 response the access token is refreshed and the request is retried
 * once, matching the behaviour of `ApiClient.doFetch`.
 */
async function fetchAttachmentBlob(eventId: string, attachmentId: string): Promise<Blob> {
  let token = useAuthStore.getState().accessToken;
  let res = await downloadAttachment(eventId, attachmentId, token);

  if (res.status === 401) {
    const client = getApiClient();
    const refreshResult = await client.refreshAccessTokenResult();
    if (refreshResult.status === 'unauthorized') {
      client.handleUnauthorized();
      throw new Error('Your session has expired. Please sign in again.');
    }
    if (refreshResult.status === 'unavailable') {
      throw new Error('Unable to renew your session. Check your connection and try again.');
    }
    token = refreshResult.token;
    res = await downloadAttachment(eventId, attachmentId, token);
  }

  if (res.status === 401) {
    getApiClient().handleUnauthorized();
    throw new Error('Your session has expired. Please sign in again.');
  }

  if (!res.ok) {
    throw new Error(`Failed to load attachment (HTTP ${res.status})`);
  }
  return res.blob();
}
import {
  utcToWallClock,
  wallClockToUtc,
  wallDateToUtc,
  shiftWallDate,
} from '@/lib/timezones';
import { usePreferences } from '@/lib/usePreferences';
import { WallTimePicker } from './WallTimePicker';
import { WallDatePicker } from './WallDatePicker';
import { RecurrenceEditor } from './RecurrenceEditor';
import { EventCalendarReminder } from './CalendarReminderSettings';
import { ColorPicker } from '@/components/shared/ColorPicker';
import { useI18n } from '@/lib/useI18n';
import { colorForDisplay } from '@/lib/colors';
import {
  changedEventValues,
  conflictRetryBaseValues,
  eventMutationPath,
  eventMutationTarget,
  type RecurrenceMutationEvent,
} from '@/lib/event-mutation';


interface Calendar {
  group_id?: string | null;
  id: string;
  name: string;
  color: string;
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
  default_event_assignment?: 'creator' | 'all' | 'none';
}

interface EventData {
  id?: string;
  calendar_id: string;
  attendee_group_id?: string | null;
  title: string;
  description?: string;
  start_at: string;
  end_at: string;
  all_day: boolean;
  location?: string;
  label_color?: string | null;
  url?: string | null;
  recurrence_rule?: string;
  recurrence_until?: string | null;
  parent_event_id?: string | null;
  status?: string;
  pinned?: boolean;
  reminder_offsets?: number[];
  event_reminder_default?: ReminderRule;
  version?: number;
  series_version?: number;
  recurrence_series_id?: string | null;
  occurrence_start?: string | null;
}

interface Props {
  event?: EventData | null;
  defaultStart?: string;
  defaultEnd?: string;
  defaultCalendarId?: string;
  calendars: Calendar[];
  /**
   * Effective display timezone resolved by the parent (view-override > user
   * settings > browser). Used as the default input timezone.
   */
  displayTz?: string;
  onClose: () => void;
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

/** Difference in minutes between two `YYYY-MM-DDTHH:MM` wall-clock strings. */
function minutesBetween(startLocal: string, endLocal: string): number {
  const s = new Date(startLocal).getTime();
  const e = new Date(endLocal).getTime();
  if (Number.isNaN(s) || Number.isNaN(e)) return 60;
  return Math.round((e - s) / 60000);
}

/** Add `minutes` to a `YYYY-MM-DDTHH:MM` wall-clock string, preserving the format. */
function addMinutesLocal(local: string, minutes: number): string {
  const d = new Date(local);
  if (Number.isNaN(d.getTime())) return local;
  d.setMinutes(d.getMinutes() + minutes);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/**
 * Replace the date portion of a `YYYY-MM-DDTHH:MM` string while preserving
 * the time. Used by the date-only input so toggling all-day on/off doesn't
 * destroy the user's chosen time.
 */
function replaceDatePart(local: string, dateStr: string): string {
  const time = local && local.length >= 16 ? local.slice(11, 16) : '00:00';
  return `${dateStr}T${time}`;
}

/** Replace the time portion (HH:MM) of a "YYYY-MM-DDTHH:MM" wall-clock string. */
function replaceTimePart(local: string, timeStr: string): string {
  const date = local && local.length >= 10 ? local.slice(0, 10) : new Date().toISOString().slice(0, 10);
  const time = /^\d{2}:\d{2}$/.test(timeStr) ? timeStr : '00:00';
  return `${date}T${time}`;
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

class ApiEnvelopeError extends Error {
  constructor(
    message: string,
    public readonly code?: string,
    public readonly details?: Record<string, unknown>,
  ) {
    super(message);
    this.name = "ApiEnvelopeError";
  }
}

interface SaveRequest {
  scope?: EventScope;
  retry?: {
    id: string;
    version: number;
    baseValues: Record<string, unknown>;
  };
}

interface DeleteRequest {
  scope?: EventScope;
  retry?: {
    id: string;
    version: number;
  };
}

function requireApiData<T>(response: ApiResponse<T>): T {
  if (response.error) {
    throw new ApiEnvelopeError(response.error.message, response.error.code, response.error.details);
  }
  if (response.data === null) {
    throw new ApiEnvelopeError("The server returned no data.");
  }
  return response.data;
}

export function EventEditorDialog({ event, defaultStart, defaultEnd, defaultCalendarId, calendars, displayTz, onClose }: Props) {
  const { tr } = useI18n();
  const queryClient = useQueryClient();
  const prefs = usePreferences();
  const currentUserId = useAuthStore((state) => state.user?.id);
  const isEdit = !!event?.id;

  const [calendarId, setCalendarId] = useState(event?.calendar_id ?? defaultCalendarId ?? calendars[0]?.id ?? '');
  // Wall-clock inputs are always interpreted in the calendar's effective
  // display timezone (view-override > user setting > browser). Storage is
  // always UTC; this dialog never persists a per-event timezone.
  const tz = displayTz ?? prefs.tz;

  const [title, setTitle] = useState(event?.title ?? '');
  const [description, setDescription] = useState(event?.description ?? '');
  const [startAt, setStartAt] = useState(() => {
    const iso = event?.start_at ?? defaultStart ?? new Date().toISOString();
    return utcToWallClock(iso, event?.all_day ? 'UTC' : tz);
  });
  const [endAt, setEndAt] = useState(() => {
    const iso = event?.end_at ?? defaultEnd ?? new Date(Date.now() + 3600_000).toISOString();
    const wallClock = utcToWallClock(iso, event?.all_day ? 'UTC' : tz);
    return event?.all_day && wallClock.endsWith('T00:00')
      ? `${shiftWallDate(wallClock.slice(0, 10), -1)}${wallClock.slice(10)}`
      : wallClock;
  });
  // Tracks whether the user has manually edited the end time. While false, we
  // auto-shift the end by the same delta as the start so the duration stays
  // stable when the user picks a new start.
  const [endManuallyEdited, setEndManuallyEdited] = useState(false);
  const [allDay, setAllDay] = useState(event?.all_day ?? false);
  const [location, setLocation] = useState(event?.location ?? '');
  const [url, setUrl] = useState(event?.url ?? '');
  const [pinned, setPinned] = useState(event?.pinned ?? false);
  const [participantIds, setParticipantIds] = useState<string[]>([]);
  const [optionalParticipantIds, setOptionalParticipantIds] = useState<string[]>([]);
  const [optionalAttendeesTouched, setOptionalAttendeesTouched] = useState(false);
  const [assignmentNotice, setAssignmentNotice] = useState<string | null>(null);
  const assignmentTouched = useRef(false);
  const [participantSearch, setParticipantSearch] = useState('');
  const invitees = useQuery({
    queryKey: ['event-invitees', calendarId],
    enabled: Boolean(calendarId),
    queryFn: async () => requireApiData(await getApiClient().get<Person[]>(`/api/v1/events/invitees?calendar_id=${encodeURIComponent(calendarId)}`)),
  });
  const eventAttendees = useQuery({
    queryKey: ['event-attendees', event?.id],
    enabled: Boolean(isEdit && event?.id),
    queryFn: async () => requireApiData(await getApiClient().get<EventAttendee[]>(`/api/v1/events/${event!.id}/attendees`)),
  });
  const seriesEvent = useQuery({
    queryKey: ['event-series', event?.parent_event_id],
    enabled: Boolean(isEdit && event?.parent_event_id),
    queryFn: async () => requireApiData(
      await getApiClient().get<EventData>(`/api/v1/events/${event!.parent_event_id}`),
    ),
  });
  useEffect(() => {
    if (isEdit && eventAttendees.data && !optionalAttendeesTouched) {
      setOptionalParticipantIds(eventAttendees.data.filter((attendee) => attendee.is_optional).map((attendee) => attendee.user_id));
    }
  }, [eventAttendees.data, isEdit, optionalAttendeesTouched]);
  const groupId = calendars.find((calendar) => calendar.id === calendarId)?.group_id;
  const visibleInvitees = (invitees.data ?? []).filter((person) =>
    person.display_name.toLocaleLowerCase().includes(participantSearch.trim().toLocaleLowerCase()),
  );
  useEffect(() => {
    if (isEdit || !invitees.data) return;
    const eligibleIds = new Set(invitees.data.map((person) => person.id));
    if (assignmentTouched.current) {
      setOptionalParticipantIds((current) => current.filter((id) => eligibleIds.has(id)));
      setParticipantIds((current) => {
        const eligible = current.filter((id) => eligibleIds.has(id));
        if (current.length !== eligible.length) setAssignmentNotice('People outside the selected calendar were removed.');
        return eligible;
      });
      return;
    }
    const selectedCalendar = calendars.find((calendar) => calendar.id === calendarId);
    if (!selectedCalendar) return;
    switch (selectedCalendar?.default_event_assignment ?? (selectedCalendar?.group_id ? 'all' : 'creator')) {
      case 'creator':
        {
        const selected = invitees.data.find((person) => person.user_id === currentUserId)?.id
          ? [invitees.data.find((person) => person.user_id === currentUserId)!.id]
          : [];
        setParticipantIds(selected);
        setOptionalParticipantIds([]);
        break;
        }
      case 'all':
        setParticipantIds([...eligibleIds]);
        setOptionalParticipantIds([]);
        break;
      case 'none':
        setParticipantIds([]);
        setOptionalParticipantIds([]);
        break;
    }
  }, [invitees.data, isEdit, calendars, calendarId, groupId, currentUserId]);
  const [useLabelColor, setUseLabelColor] = useState(Boolean(event?.label_color));
  const [labelColor, setLabelColor] = useState(colorForDisplay(event?.label_color));
  const [recurrenceRule, setRecurrenceRule] = useState<string | null>(event?.recurrence_rule ?? null);
  const [reminderMode, setReminderMode] = useState<ReminderRule['mode']>(
    () => event?.event_reminder_default?.mode ?? 'inherit',
  );
  const [reminderOffsets, setReminderOffsets] = useState<ReminderRule['reminder_offsets']>(
    () => event?.event_reminder_default?.reminder_offsets ?? [],
  );
  const [reminderTime, setReminderTime] = useState(
    () => event?.event_reminder_default?.time_of_day ?? '09:00',
  );
  const [reminderRepeat, setReminderRepeat] = useState<number | null>(
    () => event?.event_reminder_default?.repeat_minutes ?? null,
  );
  const [reminderChanged, setReminderChanged] = useState(false);
  const reminderDefault: ReminderRule = {
    mode: reminderMode,
    reminder_offsets: reminderMode === 'custom' ? [...reminderOffsets].sort((a, b) => a - b) : [],
    time_of_day: reminderTime,
    repeat_minutes: reminderRepeat,
  };
  // When editing a recurring event we ask the user to choose the scope
  // (this / this_and_future / all). `scopePrompt` controls which dialog is
  // active. `null` means no scope dialog is open.
  const [scopePrompt, setScopePrompt] = useState<'save' | 'delete' | null>(null);
  // Visibility of the dedicated "Serie bearbeiten" dialog (recurrence rule
  // editor + restore-deleted-occurrences panel). Decoupling this from the
  // main editor keeps the primary form short and matches the user's mental
  // model of "event details" vs. "series rules".
  const [seriesEditorOpen, setSeriesEditorOpen] = useState(false);
  // A series instance has either its own RRULE (master) or a parent_event_id
  // (override). Both should trigger the scope dialog on edit/delete.
  const isRecurring = isEdit && Boolean(event?.recurrence_rule || event?.parent_event_id);
  const isOverride = isEdit && Boolean(event?.parent_event_id);
  const [error, setError] = useState<string | null>(null);
  // Authenticated blob preview state. Supports image/pdf/audio/video via the
  // blob URL and text via a pre-decoded `text` payload (capped server-side at
  // TEXT_PREVIEW_MAX_BYTES so a multi-MB log file doesn't blow up the DOM).
  const [preview, setPreview] = useState<
    | {
        name: string;
        url: string;
        mime: string;
        kind: Exclude<PreviewKind, null>;
        text?: string;
        truncated?: boolean;
      }
    | null
  >(null);
  const [previewLoadingId, setPreviewLoadingId] = useState<string | null>(null);
  const [downloadLoadingId, setDownloadLoadingId] = useState<string | null>(null);
  const [pendingAttachments, setPendingAttachments] = useState<File[]>([]);
  const [createdEventId, setCreatedEventId] = useState<string | null>(null);
  const [retryingAttachments, setRetryingAttachments] = useState(false);
  const [conflictData, setConflictData] = useState<{
    yourChanges: Record<string, unknown>;
    serverState: Record<string, unknown>;
    baseValues: Record<string, unknown>;
  } | null>(null);
  const [pendingSave, setPendingSave] = useState<SaveRequest | null>(null);
  const [pendingDelete, setPendingDelete] = useState<DeleteRequest | null>(null);

  // Revoke any object URL when the preview closes / dialog unmounts to avoid
  // leaking blob references in memory.
  useEffect(() => {
    return () => {
      if (preview) URL.revokeObjectURL(preview.url);
    };
  }, [preview]);

  const attachmentsQuery = useQuery({
    queryKey: ['event-attachments', event?.id],
    queryFn: async () => {
      if (!event?.id) return [] as EventAttachment[];
      const res = await getApiClient().get<EventAttachment[]>(`/api/v1/events/${event.id}/attachments`);
      if (res.error) {
        throw new Error(res.error.message);
      }
      return res.data ?? [];
    },
    enabled: Boolean(event?.id),
  });

  const saveMut = useMutation({
    mutationFn: async ({ scope, retry }: SaveRequest) => {
      const startIso = allDay
        ? wallDateToUtc(startAt.slice(0, 10), 0, 0, 'UTC')
        : wallClockToUtc(startAt, tz);
      const endIso = allDay
        ? wallDateToUtc(shiftWallDate(endAt.slice(0, 10), 1), 0, 0, 'UTC')
        : wallClockToUtc(endAt, tz);
      if (!allDay && new Date(endIso).getTime() <= new Date(startIso).getTime()) {
        throw new ApiEnvelopeError("End time must be after the start time.");
      }

      if (isEdit && event?.id) {
        const isRecurringRow = Boolean(event.recurrence_rule || event.parent_event_id);
        const calendarChanged = calendarId !== event.calendar_id;
        const allowCalendarMove = !isRecurringRow || !scope || scope === "all";
        const desiredValues: Record<string, unknown> = {
          ...(calendarChanged && allowCalendarMove ? { calendar_id: calendarId } : {}),
          ...(optionalAttendeesTouched && { optional_attendee_ids: optionalParticipantIds }),
          title,
          description: description || null,
          start_at: startIso,
          end_at: endIso,
          all_day: allDay,
          location: location || null,
          url: url || null,
          label_color: useLabelColor ? labelColor : null,
          recurrence_rule: recurrenceRule || null,
          pinned,
          ...(reminderChanged && { event_reminder_default: reminderDefault }),
        };
        const originalValues: Record<string, unknown> = {
          calendar_id: event.calendar_id,
          optional_attendee_ids: (eventAttendees.data ?? [])
            .filter((attendee) => attendee.is_optional)
            .map((attendee) => attendee.user_id),
          title: event.title,
          description: event.description ?? null,
          start_at: event.start_at,
          end_at: event.end_at,
          all_day: event.all_day,
          location: event.location ?? null,
          url: event.url ?? null,
          label_color: event.label_color ?? null,
          recurrence_rule: event.recurrence_rule ?? null,
          pinned: event.pinned ?? false,
          event_reminder_default: event.event_reminder_default ?? {
            mode: 'inherit',
            reminder_offsets: [],
            time_of_day: '09:00',
            repeat_minutes: null,
          },
        };
        const { changes, baseValues: displayedBaseValues } = changedEventValues(
          desiredValues,
          originalValues,
        );
        const usesSeriesBaseline = Boolean(scope && scope !== "this" && event.parent_event_id);
        if (usesSeriesBaseline && !seriesEvent.data) {
          throw new ApiEnvelopeError(
            "Unable to load the event series. Close the editor, refresh the calendar, and try again.",
          );
        }
        const seriesOriginalValues: Record<string, unknown> = seriesEvent.data
          ? {
              calendar_id: seriesEvent.data.calendar_id,
              optional_attendee_ids: originalValues.optional_attendee_ids,
              title: seriesEvent.data.title,
              description: seriesEvent.data.description ?? null,
              start_at: seriesEvent.data.start_at,
              end_at: seriesEvent.data.end_at,
              all_day: seriesEvent.data.all_day,
              location: seriesEvent.data.location ?? null,
              url: seriesEvent.data.url ?? null,
              label_color: seriesEvent.data.label_color ?? null,
              recurrence_rule: seriesEvent.data.recurrence_rule ?? null,
              pinned: seriesEvent.data.pinned ?? false,
              event_reminder_default: seriesEvent.data.event_reminder_default ?? originalValues.event_reminder_default,
            }
          : originalValues;
        const baseValues = Object.fromEntries(
          Object.keys(changes).map((field) => [
            field,
            usesSeriesBaseline
              ? seriesOriginalValues[field]
              : displayedBaseValues[field],
          ]),
        );
        const target = eventMutationTarget(
          event as RecurrenceMutationEvent,
          scope,
        );
        const response = await getApiClient().patch<EventData>(
          eventMutationPath({ ...target, id: retry?.id ?? target.id }),
          {
            ...changes,
            ...(Object.keys(baseValues).length > 0 && {
              base_values: retry?.baseValues ?? baseValues,
            }),
            version: retry?.version ?? target.version,
          },
        );
        return requireApiData(response);
      }

      const response = await getApiClient().post<EventData>("/api/v1/events", {
        calendar_id: calendarId,
        attendee_group_id: null,
        participant_ids: participantIds,
        optional_participant_ids: optionalParticipantIds,
        title,
        description: description || null,
        start_at: startIso,
        end_at: endIso,
        all_day: allDay,
        location: location || null,
        url: url || null,
        label_color: useLabelColor ? labelColor : null,
        recurrence_rule: recurrenceRule || null,
        pinned,
        event_reminder_default: reminderDefault,
      });
      const savedEvent = requireApiData(response);
      if (!savedEvent.id) {
        throw new ApiEnvelopeError("The created event did not include an identifier.");
      }
      return savedEvent;
    },
    onSuccess: async (savedEvent) => {
      if (!isEdit && pendingAttachments.length > 0) {
        if (!savedEvent.id) {
          setError("Event was created, but its identifier was missing. Close this dialog and reopen the event before adding attachments.");
          return;
        }
        const failedUploads: File[] = [];
        for (const file of pendingAttachments) {
          const formData = new FormData();
          formData.append("file", file);
          try {
            const uploadResponse = await getApiClient().postForm<EventAttachment>(
              `/api/v1/events/${savedEvent.id}/attachments`,
              formData,
            );
            requireApiData(uploadResponse);
          } catch {
            failedUploads.push(file);
          }
        }
        queryClient.invalidateQueries({ queryKey: ["events"] });
        if (failedUploads.length > 0) {
          setCreatedEventId(savedEvent.id);
          setPendingAttachments(failedUploads);
          setError("The event was created, but one or more attachments failed to upload. Retry the upload or close safely without creating another event.");
          return;
        }
        setPendingAttachments([]);
      }
      queryClient.invalidateQueries({ queryKey: ["events"] });
      onClose();
    },
    onError: (err: unknown, variables) => {
      if (err instanceof ApiEnvelopeError && err.code === "CONFLICT") {
        const conflict = err.details as Partial<ConflictDetails> | undefined;
        if (conflict?.reason === "target_deleted") {
          setConflictData(null);
          setPendingSave(null);
          queryClient.invalidateQueries({ queryKey: ["events"] });
          window.alert(tr("eventEditor.targetDeleted"));
          onClose();
          return;
        }
        if (conflict?.your_changes && conflict.current_server_state) {
          setPendingSave(variables);
          setConflictData({
            yourChanges: conflict.your_changes,
            serverState: conflict.current_server_state,
            baseValues: (conflict.base_values as Record<string, unknown> | undefined) ?? {},
          });
          return;
        }
      }
      setError(err instanceof Error ? err.message : "Failed to save event");
    },
  });

  async function retryPendingAttachmentUploads() {
    if (!createdEventId || retryingAttachments) return;
    setRetryingAttachments(true);
    const failedUploads: File[] = [];
    try {
      for (const file of pendingAttachments) {
        const formData = new FormData();
        formData.append("file", file);
        try {
          const uploadResponse = await getApiClient().postForm<EventAttachment>(
            `/api/v1/events/${createdEventId}/attachments`,
            formData,
          );
          requireApiData(uploadResponse);
        } catch {
          failedUploads.push(file);
        }
      }
      if (failedUploads.length > 0) {
        setPendingAttachments(failedUploads);
        setError("Some attachments still failed to upload. Please try again.");
        return;
      }
      setPendingAttachments([]);
      setCreatedEventId(null);
      queryClient.invalidateQueries({ queryKey: ["events"] });
      onClose();
    } finally {
      setRetryingAttachments(false);
    }
  }


  function handleKeepYourSave() {
    if (pendingDelete && conflictData) {
      const version = conflictData.serverState.version;
      const id = conflictData.serverState.id;
      setConflictData(null);
      setPendingDelete(null);
      if (typeof id === "string" && typeof version === "number") {
        deleteMut.mutate({ ...pendingDelete, retry: { id, version } });
      }
      return;
    }
    const version = conflictData?.serverState.version;
    const id = conflictData?.serverState.id;
    if (!pendingSave || !conflictData || typeof version !== "number" || typeof id !== "string") {
      setConflictData(null);
      setPendingSave(null);
      return;
    }
    const retry: NonNullable<SaveRequest["retry"]> = {
      id,
      version,
      baseValues: conflictRetryBaseValues(
        conflictData.yourChanges,
        conflictData.baseValues,
        conflictData.serverState,
      ),
    };
    setConflictData(null);
    setPendingSave(null);
    saveMut.mutate({ ...pendingSave, retry });
  }

  const deleteMut = useMutation({
    mutationFn: async ({ scope, retry }: DeleteRequest) => {
      if (!event?.id) throw new Error("No event to delete");
      const target = eventMutationTarget(
        event as RecurrenceMutationEvent,
        scope,
      );
      const endpoint = eventMutationPath({
        ...target,
        id: retry?.id ?? target.id,
        version: retry?.version ?? target.version,
      }, "delete");
      const response = await getApiClient().delete<{ message: string }>(endpoint);
      return requireApiData(response);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ["events"] });
      onClose();
    },
    onError: (err: unknown, variables) => {
      if (err instanceof ApiEnvelopeError && err.code === "CONFLICT") {
        const conflict = err.details as Partial<ConflictDetails> | undefined;
        if (conflict?.reason === "target_deleted") {
          setConflictData(null);
          setPendingDelete(null);
          queryClient.invalidateQueries({ queryKey: ["events"] });
          window.alert(tr("eventEditor.targetDeleted"));
          onClose();
          return;
        }
        if (conflict?.your_changes && conflict.current_server_state) {
          setPendingDelete(variables);
          setConflictData({
            yourChanges: conflict.your_changes,
            serverState: conflict.current_server_state,
            baseValues: {},
          });
          return;
        }
      }
      if (
        err instanceof ApiEnvelopeError &&
        err.code === "RESOURCE_NOT_FOUND" &&
        Boolean(event?.recurrence_rule || event?.parent_event_id)
      ) {
        setConflictData(null);
        setPendingDelete(null);
        queryClient.invalidateQueries({ queryKey: ["events"] });
        window.alert(tr("eventEditor.targetUnavailable"));
        onClose();
        return;
      }
      setError(err instanceof Error ? err.message : "Failed to delete event");
    },
  });

  const duplicateMut = useMutation({
    mutationFn: async () => {
      if (!event?.id) throw new Error('No event to duplicate');
      const res = await getApiClient().post<unknown>(`/api/v1/events/${event.id}/duplicate`, {});
      if (res.error) throw new Error(res.error.message);
      return res.data;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['events'] });
      onClose();
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to duplicate event');
    },
  });

  const uploadAttachmentMut = useMutation({
    mutationFn: async (file: File) => {
      if (!event?.id) {
        throw new Error('Please save the event before uploading attachments');
      }
      const formData = new FormData();
      formData.append('file', file);
      const res = await getApiClient().postForm<EventAttachment>(`/api/v1/events/${event.id}/attachments`, formData);
      if (res.error) {
        throw new Error(res.error.message);
      }
      return res.data;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['event-attachments', event?.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to upload attachment');
    },
  });

  const deleteAttachmentMut = useMutation({
    mutationFn: async (attachmentId: string) => {
      if (!event?.id) {
        throw new Error('Missing event id');
      }
      const res = await getApiClient().delete<{ message: string }>(
        `/api/v1/events/${event.id}/attachments/${attachmentId}`,
      );
      if (res.error) {
        throw new Error(res.error.message);
      }
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['event-attachments', event?.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to delete attachment');
    },
  });

  /**
   * Update the start and, while the user hasn't manually edited the end, shift
   * the end by the same delta so the duration stays stable.
   */
  function handleStartChange(next: string) {
    if (!next) {
      setStartAt(next);
      return;
    }
    if (!endManuallyEdited && startAt && endAt) {
      const delta = minutesBetween(startAt, endAt);
      setEndAt(addMinutesLocal(next, delta > 0 ? delta : 60));
    } else if (endAt && new Date(endAt) <= new Date(next)) {
      // Even when the user has edited the end, keep it strictly after the start.
      setEndAt(addMinutesLocal(next, 60));
    }
    setStartAt(next);
  }

  function handleEndChange(next: string) {
    setEndAt(next);
    setEndManuallyEdited(true);
  }

  /**
   * Toggle "all day" without losing the user's chosen times: when turning it
   * off we restore the previously typed time portion, when turning it on we
   * keep the time around (it just isn't shown) so a later toggle-off feels
   * non-destructive.
   */
  function handleAllDayChange(next: boolean) {
    setAllDay(next);
    if (next) {
      // Make sure end-date is on/after start-date so a fresh toggle is sane.
      if (startAt && endAt && endAt.slice(0, 10) < startAt.slice(0, 10)) {
        setEndAt(replaceDatePart(endAt, startAt.slice(0, 10)));
      }
    } else if (startAt && endAt <= startAt) {
      setEndAt(addMinutesLocal(startAt, 60));
    }
  }

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (createdEventId) {
      void retryPendingAttachmentUploads();
      return;
    }
    if (!title.trim()) {
      setError('Title is required');
      return;
    }
    if (!startAt || !endAt) {
      setError('Start and end times are required');
      return;
    }
    if (allDay) {
      const startDate = startAt.slice(0, 10);
      const endDate = endAt.slice(0, 10);
      if (endDate < startDate) {
        setError('End date must be on or after the start date');
        return;
      }
    } else if (new Date(endAt) <= new Date(startAt)) {
      setError('End time must be after the start time');
      return;
    }
    setError(null);
    if (isRecurring) {
      setScopePrompt('save');
      return;
    }
    saveMut.mutate({});
  }

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-black/40" onClick={onClose}>
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-md p-6 my-4"
          onClick={(e) => e.stopPropagation()}
          data-notification-navigation-guard="true"
          role="dialog"
          aria-label={isEdit ? 'Edit Event' : 'Create Event'}
        >
        <div className="flex items-center justify-between mb-4">
          <h2 className="font-semibold text-gray-800 text-lg">{isEdit ? 'Edit Event' : 'New Event'}</h2>
          <button onClick={onClose} className="text-gray-400 hover:text-gray-600 text-xl">×</button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-3">
          {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded">{error}</p>}

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Title *</label>
            <input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="Event title"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
              required
            />
          </div>

          {!isEdit ? (
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Calendar</label>
              <select
                value={calendarId}
                onChange={(e) => setCalendarId(e.target.value)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              >
                {calendars.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          ) : (
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">
                Calendar
                {calendarId !== event?.calendar_id && (
                  <span className="ml-2 text-amber-700">
                    (wird beim Speichern verschoben{isRecurring ? ' – nur mit Auswahl „Komplette Serie“' : ''})
                  </span>
                )}
              </label>
              <select
                value={calendarId}
                onChange={(e) => setCalendarId(e.target.value)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
                title="Termin in einen anderen Kalender verschieben"
              >
                {calendars.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          )}

          {isRecurring && (
            <div className="flex items-center justify-between gap-2 text-xs">
              <span className="flex items-center gap-1.5 text-gray-500">
                <span aria-hidden="true" className="text-green-600">↻</span>
                <span>
                  {isOverride
                    ? 'Einzeltermin aus einer Serie'
                    : 'Teil einer Wiederholungsserie'}
                </span>
              </span>
              {!isOverride && (
                <button
                  type="button"
                  onClick={() => setSeriesEditorOpen(true)}
                  className="text-green-700 hover:text-green-800 underline-offset-2 hover:underline"
                >
                  Serie bearbeiten
                </button>
              )}
            </div>
          )}

          {isEdit && <fieldset className="space-y-2 border-t border-gray-100 pt-3">
            <legend className="text-sm font-medium text-gray-700">Attendee requirements</legend>
            {eventAttendees.isPending && <p className="text-sm text-gray-500">Loading attendees…</p>}
            {eventAttendees.error && <p role="alert" className="text-sm text-red-700">{eventAttendees.error.message}</p>}
            {(eventAttendees.data ?? []).map((attendee) => (
              <label key={attendee.user_id} className="flex items-center gap-2 rounded px-2 py-1.5 text-sm text-gray-700 hover:bg-gray-50">
                <input
                  type="checkbox"
                  aria-label={`${attendee.display_name} optional`}
                  checked={optionalParticipantIds.includes(attendee.user_id)}
                  disabled={eventAttendees.isFetching || !!eventAttendees.error}
                  onChange={(change) => {
                    setOptionalAttendeesTouched(true);
                    setOptionalParticipantIds((current) => change.target.checked
                      ? [...new Set([...current, attendee.user_id])]
                      : current.filter((id) => id !== attendee.user_id));
                  }}
                />
                <span className="min-w-0 flex-1 break-words">{attendee.display_name}</span>
                <span className="text-xs text-gray-500">Optional</span>
              </label>
            ))}
            {!eventAttendees.isPending && !eventAttendees.error && eventAttendees.data?.length === 0 && (
              <p className="text-xs text-gray-500">No attendees selected.</p>
            )}
          </fieldset>}
          {!isEdit && <fieldset className="space-y-2 border-t border-gray-100 pt-3">
            <legend className="text-sm font-medium text-gray-700">Attendees</legend>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <button type="button" disabled={invitees.isFetching || !!invitees.error || !invitees.data} className="text-sm text-green-700 disabled:opacity-50" onClick={() => {
                assignmentTouched.current = true;
                const selected = (invitees.data ?? []).map((person) => person.id);
                setParticipantIds(selected);
                setOptionalParticipantIds([]);
              }}>{groupId ? 'Add all current group members' : 'Add all calendar members'}</button>
              <button type="button" disabled={invitees.isFetching || !!invitees.error || !invitees.data} className="text-sm text-green-700 disabled:opacity-50" onClick={() => {
                assignmentTouched.current = true;
                setParticipantIds([]);
                setOptionalParticipantIds([]);
              }}>No attendees</button>
              <span className="text-xs text-gray-500" aria-live="polite">
                {`${participantIds.length} selected`}
              </span>
            </div>
            {participantIds.length === 0 && <p className="text-xs text-gray-500" role="status">No attendees selected. This event will only appear on its calendar.</p>}
            {assignmentNotice && <p role="status" className="text-sm text-amber-700">{assignmentNotice}</p>}
            {participantIds.length > 0 && <ul className="flex flex-wrap gap-1.5" aria-label="Selected participants">
              {participantIds.map((id) => {
                const person = invitees.data?.find((item) => item.id === id);
                return person ? <li key={id} className="inline-flex items-center gap-1 rounded-full bg-green-50 py-1 pl-2.5 pr-1 text-sm text-green-900">
                  <span>{person.display_name}</span>
                  <button type="button" disabled={invitees.isFetching || !!invitees.error} aria-label={`Remove ${person.display_name}`} onClick={() => {
                    assignmentTouched.current = true;
                    setOptionalParticipantIds((current) => current.filter((participantId) => participantId !== id));
                    setParticipantIds((current) => current.filter((participantId) => participantId !== id));
                  }} className="inline-flex h-7 w-7 items-center justify-center rounded-full hover:bg-green-100">
                    <X size={14} aria-hidden="true" />
                  </button>
                </li> : null;
              })}
            </ul>}
            <>
              <label htmlFor="participant-search" className="block text-xs font-medium text-gray-600">Find people</label>
              <input id="participant-search" type="search" value={participantSearch} onChange={(change) => setParticipantSearch(change.target.value)} placeholder="Search participants" className="w-full rounded border border-gray-300 px-3 py-2 text-sm" />
              {invitees.isPending && <p className="text-sm text-gray-500">Loading people…</p>}
              {invitees.error && <p role="alert" className="text-xs text-red-700">{invitees.error.message}</p>}
              <div className="grid max-h-40 grid-cols-1 gap-1 overflow-y-auto sm:grid-cols-2">
                {visibleInvitees.map((person) => <div key={person.id} className="flex min-w-0 items-center gap-2 rounded px-2 py-1.5 text-sm text-gray-700 hover:bg-gray-50">
                  <label className="flex min-w-0 flex-1 items-center gap-2">
                    <input type="checkbox" disabled={invitees.isFetching || !!invitees.error} checked={participantIds.includes(person.id)} onChange={(change) => {
                      assignmentTouched.current = true;
                      const checked = change.target.checked;
                      setParticipantIds((current) => checked ? [...new Set([...current, person.id])] : current.filter((id) => id !== person.id));
                      setOptionalParticipantIds((current) => checked
                        ? current
                        : current.filter((id) => id !== person.id));
                    }} />
                    <span className="break-words">{person.display_name}</span>
                  </label>
                  {participantIds.includes(person.id) && <label className="ml-auto flex shrink-0 items-center gap-1 text-xs text-gray-500">
                    <input
                      type="checkbox"
                      aria-label={`${person.display_name} optional`}
                      checked={optionalParticipantIds.includes(person.id)}
                      onChange={(change) => setOptionalParticipantIds((current) => change.target.checked
                        ? [...new Set([...current, person.id])]
                        : current.filter((id) => id !== person.id))}
                    />
                    Optional
                  </label>}
                </div>)}
                {!invitees.isPending && !invitees.error && visibleInvitees.length === 0 && <p className="col-span-full text-sm text-gray-500">No matching people</p>}
              </div>
            </>
          </fieldset>}
          <div className="flex items-center gap-2">
            <input
              id="allDay"
              type="checkbox"
              checked={allDay}
              onChange={(e) => handleAllDayChange(e.target.checked)}
              className="rounded"
            />
            <label htmlFor="allDay" className="text-sm text-gray-700">All day</label>
          </div>

          <div className="flex items-center gap-2">
            <input
              id="pinEvent"
              type="checkbox"
              checked={pinned}
              onChange={(e) => setPinned(e.target.checked)}
              className="rounded"
            />
            <label htmlFor="pinEvent" className="text-sm text-gray-700">
              📌 Pin event
              <span className="ml-1 text-xs text-gray-400">(shown first in its day)</span>
            </label>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium text-gray-600">When</span>
              <span
                className="text-xs px-2 py-0.5 bg-gray-100 text-gray-600 rounded-full"
                title="Timezone used for this event's wall-clock times"
              >
                {tz}
              </span>
            </div>
            <div className="grid grid-cols-[3rem_1fr] items-center gap-x-3 gap-y-2">
              <label htmlFor="event-start-date" className="text-xs text-gray-600">Start</label>
              <div className="flex flex-wrap items-center gap-2">
                <WallDatePicker
                  value={startAt.slice(0, 10)}
                  onChange={(d) => handleStartChange(replaceDatePart(startAt, d))}
                  dateFormat={prefs.dateFormat}
                  locale={prefs.locale}
                  ariaLabel="Start date"
                  required
                />
                {!allDay && (
                  <WallTimePicker
                    value={startAt.slice(11, 16)}
                    onChange={(t) => handleStartChange(replaceTimePart(startAt, t))}
                    timeFormat={prefs.timeFormat}
                    locale={prefs.locale}
                    ariaLabel="Start time"
                  />
                )}
              </div>
              <label htmlFor="event-end-date" className="text-xs text-gray-600">End</label>
              <div className="flex flex-wrap items-center gap-2">
                <WallDatePicker
                  value={endAt.slice(0, 10)}
                  onChange={(d) => handleEndChange(replaceDatePart(endAt, d))}
                  dateFormat={prefs.dateFormat}
                  locale={prefs.locale}
                  min={startAt.slice(0, 10)}
                  ariaLabel="End date"
                  required
                />
                {!allDay && (
                  <WallTimePicker
                    value={endAt.slice(11, 16)}
                    onChange={(t) => handleEndChange(replaceTimePart(endAt, t))}
                    timeFormat={prefs.timeFormat}
                    locale={prefs.locale}
                    ariaLabel="End time"
                  />
                )}
              </div>
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Location</label>
            <input
              value={location}
              onChange={(e) => setLocation(e.target.value)}
              placeholder="Optional location"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">URL</label>
            <input
              type="url"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              placeholder="https://example.com"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="mb-2 flex items-center justify-between gap-3 text-xs font-medium text-gray-600">
              <span>{tr('colorPicker.eventLabel')}</span>
              <input
                type="checkbox"
                checked={useLabelColor}
                onChange={(e) => setUseLabelColor(e.target.checked)}
                className="size-4 accent-green-700"
              />
            </label>
            <ColorPicker value={labelColor} onChange={setLabelColor} disabled={!useLabelColor} label={tr('colorPicker.eventLabel')} />
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Description</label>
            <textarea
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Optional description"
              rows={2}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm resize-none"
            />
          </div>

          <div className="space-y-2 rounded border border-gray-200 bg-gray-50 p-3">
            <div className="flex items-center justify-between">
              <label className="text-xs font-medium text-gray-600">Attachments</label>
              <label className="cursor-pointer text-xs text-green-700 hover:text-green-800">
                + Add file
                <input
                  type="file"
                  className="hidden"
                  onChange={(e) => {
                    const file = e.target.files?.[0];
                    if (!file) {
                      e.currentTarget.value = '';
                      return;
                    }
                    if (isEdit && event?.id) {
                      uploadAttachmentMut.mutate(file);
                    } else {
                      setPendingAttachments((prev) => [...prev, file]);
                    }
                    e.currentTarget.value = '';
                  }}
                  disabled={uploadAttachmentMut.isPending || saveMut.isPending}
                />
              </label>
            </div>

            {!isEdit && pendingAttachments.length === 0 && (
              <p className="text-xs text-gray-500">No attachments selected yet.</p>
            )}

            {!isEdit && pendingAttachments.length > 0 && (
              <ul className="space-y-1">
                {pendingAttachments.map((file, index) => (
                  <li key={`${file.name}-${file.size}-${index}`} className="flex items-center justify-between gap-2 rounded bg-white px-2 py-1.5 text-xs">
                    <div className="min-w-0">
                      <p className="truncate font-medium text-gray-700">{file.name}</p>
                      <p className="text-gray-500">{formatBytes(file.size)} • {file.type || 'application/octet-stream'}</p>
                    </div>
                    <button
                      type="button"
                      onClick={() => setPendingAttachments((prev) => prev.filter((_, i) => i !== index))}
                      className="rounded border border-red-300 px-2 py-1 text-red-600 hover:bg-red-50"
                    >
                      Remove
                    </button>
                  </li>
                ))}
              </ul>
            )}

            {isEdit && event?.id && (
              <>
                {attachmentsQuery.isLoading && <p className="text-xs text-gray-500">Loading attachments…</p>}

                {attachmentsQuery.isError && (
                  <p className="text-xs text-red-600">
                    Failed to load attachments
                    {attachmentsQuery.error instanceof Error && attachmentsQuery.error.message
                      ? `: ${attachmentsQuery.error.message}`
                      : '.'}
                  </p>
                )}

                {!attachmentsQuery.isLoading &&
                  !attachmentsQuery.isError &&
                  (attachmentsQuery.data?.length ?? 0) === 0 && (
                    <p className="text-xs text-gray-500">No attachments yet.</p>
                  )}

                {!attachmentsQuery.isError && (
                  <ul className="space-y-1">
                    {(attachmentsQuery.data ?? []).map((a) => {
                      const previewKind = getPreviewKind(a.mime_type, a.original_name);
                      const isLoadingPreview = previewLoadingId === a.id;
                      const isLoadingDownload = downloadLoadingId === a.id;
                      return (
                        <li key={a.id} className="flex items-center justify-between gap-2 rounded bg-white px-2 py-1.5 text-xs">
                          <div className="min-w-0">
                            <p className="truncate font-medium text-gray-700">{a.original_name}</p>
                            <p className="text-gray-500">{formatBytes(a.size_bytes)} • {a.mime_type}</p>
                          </div>
                          <div className="flex shrink-0 items-center gap-1">
                            {previewKind && (
                              <button
                                type="button"
                                onClick={async () => {
                                  if (!event?.id) return;
                                  setPreviewLoadingId(a.id);
                                  setError(null);
                                  try {
                                    const blob = await fetchAttachmentBlob(event.id, a.id);
                                    const url = URL.createObjectURL(blob);
                                    let text: string | undefined;
                                    let truncated = false;
                                    if (previewKind === 'text') {
                                      if (blob.size > TEXT_PREVIEW_MAX_BYTES) {
                                        text = await blob.slice(0, TEXT_PREVIEW_MAX_BYTES).text();
                                        truncated = true;
                                      } else {
                                        text = await blob.text();
                                      }
                                    }
                                    setPreview({
                                      name: a.original_name,
                                      url,
                                      mime: a.mime_type,
                                      kind: previewKind,
                                      text,
                                      truncated,
                                    });
                                  } catch (err) {
                                    setError((err as Error).message);
                                  } finally {
                                    setPreviewLoadingId(null);
                                  }
                                }}
                                disabled={isLoadingPreview}
                                className="rounded border border-gray-300 px-2 py-1 text-gray-700 hover:bg-gray-50 disabled:opacity-50"
                              >
                                {isLoadingPreview ? '…' : 'Preview'}
                              </button>
                            )}
                            <button
                              type="button"
                              onClick={async () => {
                                if (!event?.id) return;
                                setDownloadLoadingId(a.id);
                                setError(null);
                                let objectUrl: string | null = null;
                                try {
                                  const blob = await fetchAttachmentBlob(event.id, a.id);
                                  objectUrl = URL.createObjectURL(blob);
                                  const link = document.createElement('a');
                                  link.href = objectUrl;
                                  link.download = a.original_name;
                                  document.body.appendChild(link);
                                  link.click();
                                  link.remove();
                                } catch (err) {
                                  setError((err as Error).message);
                                } finally {
                                  if (objectUrl) {
                                    setTimeout(() => URL.revokeObjectURL(objectUrl as string), 60_000);
                                  }
                                  setDownloadLoadingId(null);
                                }
                              }}
                              disabled={isLoadingDownload}
                              className="rounded border border-gray-300 px-2 py-1 text-gray-700 hover:bg-gray-50 disabled:opacity-50"
                            >
                              {isLoadingDownload ? '…' : 'Download'}
                            </button>
                            <button
                              type="button"
                              onClick={() => deleteAttachmentMut.mutate(a.id)}
                              disabled={deleteAttachmentMut.isPending}
                              className="rounded border border-red-300 px-2 py-1 text-red-600 hover:bg-red-50 disabled:opacity-50"
                            >
                              Remove
                            </button>
                          </div>
                        </li>
                      );
                    })}
                  </ul>
                )}
              </>
            )}
          </div>

          {/*
            For unsaved/new events the recurrence rule is set inline so the
            user can promote a one-off event to a series in a single dialog.
            For already-saved recurring events the rule (and the deleted-
            occurrence restore tools) live in the dedicated SeriesEditorDialog
            opened via "Serie bearbeiten" above.
          */}
          {!isRecurring && (
            <RecurrenceEditor
              value={recurrenceRule}
              onChange={setRecurrenceRule}
              startAt={startAt}
              prefs={prefs}
            />
          )}

          <div className="space-y-3 border-t border-gray-200 pt-3">
            {event?.id && <EventCalendarReminder eventId={event.id} />}
            <label className="flex flex-col gap-1 text-xs font-medium text-gray-600">
              {tr('reminders.shared')}
              <select value={reminderMode} onChange={(change) => {
                const mode = change.target.value;
                if (mode !== 'inherit' && mode !== 'off' && mode !== 'custom') return;
                setReminderMode(mode);
                if (mode === 'custom' && reminderOffsets.length === 0) setReminderOffsets([1440]);
                setReminderChanged(true);
              }} className="rounded border border-gray-300 px-2 py-2 text-sm">
                <option value="inherit">{tr('reminders.inherit')}</option>
                <option value="off">{tr('reminders.disabled')}</option>
                <option value="custom">{tr('reminders.custom')}</option>
              </select>
            </label>
            {reminderMode === 'custom' && <fieldset className="space-y-3 text-xs text-gray-600">
              <legend className="font-medium">{tr('reminders.offsets')}</legend>
              <div className="grid grid-cols-2 gap-2">
                {REMINDER_OFFSETS.map((offset) => {
                  const selected = reminderOffsets.includes(offset);
                  const limitReached = reminderOffsets.length >= 3 && !selected;
                  return <label key={offset} className="flex items-center gap-2">
                    <input type="checkbox" checked={selected} disabled={limitReached}
                      onChange={() => {
                        setReminderOffsets((current) => current.includes(offset)
                          ? current.filter((value) => value !== offset)
                          : [...current, offset].sort((left, right) => left - right));
                        setReminderChanged(true);
                      }} />
                    {tr(`reminders.offset${offset}`)}
                  </label>;
                })}
              </div>
              {reminderOffsets.length >= 3 && <p>{tr('reminders.offsetLimit')}</p>}
              {reminderOffsets.length === 0 && <p role="alert" className="text-red-600">{tr('reminders.customRequiresOffset')}</p>}
              <label className="flex flex-col gap-1">{tr('reminders.time')}
                <input type="time" value={reminderTime} onChange={(change) => {
                  setReminderTime(change.target.value);
                  setReminderChanged(true);
                }} className="rounded border border-gray-300 px-2 py-2" />
              </label>
              <label className="flex flex-col gap-1">{tr('reminders.repeat')}
                <select value={reminderRepeat ?? ''} onChange={(change) => {
                  setReminderRepeat(change.target.value ? Number(change.target.value) : null);
                  setReminderChanged(true);
                }} className="rounded border border-gray-300 px-2 py-2">
                  <option value="">{tr('reminders.once')}</option>
                  <option value={60}>{tr('reminders.hourly')}</option>
                  <option value={1440}>{tr('reminders.daily')}</option>
                  <option value={10080}>{tr('reminders.weekly')}</option>
                </select>
              </label>
              {reminderRepeat !== null && <p>{tr('reminders.untilConfirmed')}</p>}
            </fieldset>}
          </div>

          <div className="flex gap-2 pt-2">
            <button
              type="submit"
              disabled={saveMut.isPending || retryingAttachments || (reminderMode === 'custom' && reminderOffsets.length === 0) || (!isEdit && (invitees.isFetching || !!invitees.error || !invitees.data)) || (isEdit && optionalAttendeesTouched && eventAttendees.isFetching)}
              className="flex-1 bg-green-600 text-white py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
            >
              {retryingAttachments
                ? "Retrying attachments…"
                : saveMut.isPending
                  ? "Saving…"
                  : createdEventId
                    ? "Retry attachment upload"
                    : isEdit
                      ? "Save changes"
                      : "Create"}
            </button>
            {isEdit && event?.id && (
              <button
                type="button"
                onClick={() => duplicateMut.mutate()}
                disabled={duplicateMut.isPending}
                className="px-3 border border-gray-300 text-gray-700 py-2 rounded text-sm hover:bg-gray-50 disabled:opacity-50"
                title="Diesen Termin (oder die ganze Serie) als Kopie anlegen"
              >
                {duplicateMut.isPending ? 'Dupliziere…' : 'Duplizieren'}
              </button>
            )}
            {isEdit && (
              <button
                type="button"
                onClick={() => {
                  if (isRecurring) {
                    setScopePrompt('delete');
                    return;
                  }
                  if (window.confirm('Delete this event?')) deleteMut.mutate({});
                }}
                disabled={deleteMut.isPending}
                className="px-4 border border-red-300 text-red-600 py-2 rounded text-sm hover:bg-red-50 disabled:opacity-50"
              >
                Delete
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              className="px-4 border border-gray-300 text-gray-600 py-2 rounded text-sm hover:bg-gray-50"
            >
              Cancel
            </button>
          </div>
        </form>
        </div>
      </div>
      {conflictData && (
        <ConflictDialog
          yourChanges={conflictData.yourChanges}
          serverState={conflictData.serverState}
          onKeepYours={handleKeepYourSave}
          onAcceptServer={() => {
            setConflictData(null);
            setPendingSave(null);
            setPendingDelete(null);
            queryClient.invalidateQueries({ queryKey: ["events"] });
            onClose();
          }}
          onClose={() => {
            setConflictData(null);
            setPendingSave(null);
            setPendingDelete(null);
          }}
        />
      )}
      {scopePrompt && (
        <RecurrenceScopeDialog
          mode={scopePrompt}
          isOverride={isOverride}
          occurrenceLabel={event ? new Date(event.start_at).toLocaleDateString('de-DE') : undefined}
          onCancel={() => setScopePrompt(null)}
          onConfirm={(scope) => {
            const action = scopePrompt;
            setScopePrompt(null);
            if (action === 'save') {
              saveMut.mutate({ scope });
            } else {
              deleteMut.mutate({ scope });
            }
          }}
        />
      )}
      {seriesEditorOpen && (
        <SeriesEditorDialog
          recurrenceRule={recurrenceRule}
          onChangeRecurrence={setRecurrenceRule}
          startAt={startAt}
          prefs={prefs}
          eventId={event?.id ?? null}
          displayTz={tz}
          onClose={() => setSeriesEditorOpen(false)}
        />
      )}
      {preview && (
        <div
          className="fixed inset-0 z-[60] flex items-center justify-center bg-black/70 p-4"
          onClick={() => setPreview(null)}
          role="dialog"
          aria-label={`Preview ${preview.name}`}
        >
          <div
            className="flex h-full max-h-[90vh] w-full max-w-4xl flex-col overflow-hidden rounded-lg bg-white shadow-xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-gray-200 px-4 py-2">
              <p className="truncate text-sm font-medium text-gray-700">{preview.name}</p>
              <div className="flex items-center gap-2">
                <a
                  href={preview.url}
                  download={preview.name}
                  className="rounded border border-gray-300 px-2 py-1 text-xs text-gray-700 hover:bg-gray-50"
                >
                  Download
                </a>
                <button
                  type="button"
                  onClick={() => setPreview(null)}
                  className="rounded px-2 py-1 text-xl leading-none text-gray-400 hover:text-gray-600"
                  aria-label="Close preview"
                >
                  ×
                </button>
              </div>
            </div>
            {preview.kind === 'image' ? (
              <div className="flex flex-1 items-center justify-center overflow-auto bg-gray-100 p-4">
                <img
                  src={preview.url}
                  alt={preview.name}
                  className="max-h-full max-w-full object-contain"
                />
              </div>
            ) : preview.kind === 'audio' ? (
              <div className="flex flex-1 items-center justify-center bg-gray-100 p-6">
                <audio controls src={preview.url} className="w-full max-w-xl">
                  Your browser does not support the audio element.
                </audio>
              </div>
            ) : preview.kind === 'video' ? (
              <div className="flex flex-1 items-center justify-center bg-black p-2">
                <video controls src={preview.url} className="max-h-full max-w-full">
                  Your browser does not support the video element.
                </video>
              </div>
            ) : preview.kind === 'text' ? (
              <div className="flex flex-1 flex-col overflow-hidden bg-gray-50">
                {preview.truncated && (
                  <p className="border-b border-amber-200 bg-amber-50 px-4 py-2 text-xs text-amber-800">
                    Showing the first {Math.round(TEXT_PREVIEW_MAX_BYTES / 1024)} KB.
                    Download the file to see the rest.
                  </p>
                )}
                <pre className="flex-1 overflow-auto whitespace-pre-wrap break-words p-4 font-mono text-xs text-gray-800">
                  {preview.text ?? ''}
                </pre>
              </div>
            ) : (
              <iframe
                src={preview.url}
                title={`Preview of ${preview.name}`}
                className="h-full w-full flex-1 bg-gray-100"
              />
            )}
          </div>
        </div>
      )}
    </div>
  );
}
