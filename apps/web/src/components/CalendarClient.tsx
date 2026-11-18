'use client';
import { useRef, useState, useCallback, useEffect } from 'react';
import FullCalendar from '@fullcalendar/react';
import dayGridPlugin from '@fullcalendar/daygrid';
import timeGridPlugin from '@fullcalendar/timegrid';
import interactionPlugin, { type EventResizeDoneArg } from "@fullcalendar/interaction";
import luxon3Plugin from '@fullcalendar/luxon3';
import type { DateSelectArg, EventClickArg, EventDropArg } from "@fullcalendar/core";
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { getGermanPublicHolidays, germanStatesForProfile, taskOccurrenceKey, type ConflictDetails, type Event, type Task, type Person } from "@timeleaf/shared";
import { useAuthStore } from '@/store/auth.store';
import { EventEditorDialog } from './calendar/EventEditorDialog';
import { EventDetailDialog } from './calendar/EventDetailDialog';
import { EventSearch } from './calendar/EventSearch';
import { ConflictDialog } from './ConflictDialog';
import { TaskEditorDialog } from './tasks/TaskEditorDialog';
import {
  TIMEZONES,
  wallDateToUtc,
  utcToWallDate,
  shiftWallDate,
  getBrowserTimezone,
  getEffectiveDisplayTz,
  getViewTimezoneOverride,
  setViewTimezoneOverride,
  calendarDateSpan,
} from '@/lib/timezones';
import { getFullCalendarFormats } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';
import { useCalendarVisibilityStore } from "@/store/calendar-visibility.store";
import { useI18n } from '@/lib/useI18n';
import { colorForDisplay } from '@/lib/colors';
import { isNotificationUuid, NOTIFICATION_OPENED_EVENT } from '@/lib/notification-navigation';
import {
  changedEventValues,
  conflictRetryBaseValues,
  eventMutationPath,
  eventMutationTarget,
  type EventMutationTarget,
} from '@/lib/event-mutation';

interface CalendarFC {
  id: string;
  name: string;
  color: string;
  owner_id: string | null;
  role?: 'owner' | 'member' | 'reader';
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
}

interface CalendarEvent {
  id: string;
  title: string;
  start: string;
  end: string;
  allDay: boolean;
  backgroundColor: string;
  borderColor: string;
  textColor: string;
  extendedProps: {
    raw?: Event;
    calendarColor?: string;
    pinnedSort?: number;
    spanSort?: number;
    promotedSpan?: boolean;
    publicHoliday?: boolean;
  };
  classNames?: string[];
  startEditable?: boolean;
  durationEditable?: boolean;
}

interface PendingCreate {
  start: string;
  end: string;
  calendarId: string;
}

interface PendingEventMutation {
  target: EventMutationTarget;
  changes: Record<string, unknown>;
  baseValues: Record<string, unknown>;
}

function getReadableTextColor(color: string): string {
  const hex = color.trim().replace('#', '');
  if (!/^(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(hex)) {
    return '#ffffff';
  }

  const normalized = hex.length === 3
    ? hex.split('').map((ch) => `${ch}${ch}`).join('')
    : hex;

  const rgb = normalized.length === 8 ? normalized.slice(0, 6) : normalized;
  const alpha = normalized.length === 8 ? parseInt(normalized.slice(6, 8), 16) / 255 : 1;
  const r = parseInt(rgb.slice(0, 2), 16) * alpha + 255 * (1 - alpha);
  const g = parseInt(rgb.slice(2, 4), 16) * alpha + 255 * (1 - alpha);
  const b = parseInt(rgb.slice(4, 6), 16) * alpha + 255 * (1 - alpha);
  const luminance = 0.299 * r + 0.587 * g + 0.114 * b;

  return luminance > 160 ? '#111827' : '#ffffff';
}

export function CalendarClient() {
  const calendarRef = useRef<FullCalendar>(null);
  const queryClient = useQueryClient();
  const visibility = useCalendarVisibilityStore((state) => state.visibility);
  const user = useAuthStore((s) => s.user);
  const prefs = usePreferences();
  const { tr } = useI18n();
  const fcFormats = getFullCalendarFormats(prefs.timeFormat, prefs.dateFormat);
  const [viewTzOverride, setViewTzOverrideState] = useState<string | null>(null);
  const [activeView, setActiveView] = useState('dayGridMonth');
  const [detailEvent, setDetailEvent] = useState<Event | null>(null);
  const [notificationError, setNotificationError] = useState<string | null>(null);
  const [seriesFallback, setSeriesFallback] = useState(false);
  const [notificationContext, setNotificationContext] = useState<{
    notificationId: string;
    ownerUserId: string;
    eventId: string;
    seriesFallback: boolean;
  } | null>(null);
  const openedNotifications = useRef(new Set<string>());
  // Hydrate from LocalStorage on the client only, to avoid SSR/CSR mismatches.
  useEffect(() => {
    setViewTzOverrideState(getViewTimezoneOverride());
  }, []);
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    if (params.get('notificationStatus') === 'accountMismatch') {
      setNotificationError(tr('notifications.accountMismatch'));
      window.history.replaceState(null, '', '/calendar');
      return;
    }

    const eventId = params.get('notificationEvent');
    const notificationId = params.get('notificationId');
    const ownerUserId = params.get('notificationUser');
    if (!eventId || !notificationId || !ownerUserId || !user?.id) return;
    let cancelled = false;
    const clearTargetQuery = () => window.history.replaceState(null, '', '/calendar');
    const fail = () => {
      if (cancelled) return;
      setNotificationError(tr('notifications.targetUnavailable'));
      setNotificationContext(null);
      if (useAuthStore.getState().user?.id === ownerUserId) {
        try {
          sessionStorage.removeItem('timeleaf.pending-notification-navigation');
        } catch {
          // Ignore unavailable browser storage.
        }
      }
      clearTargetQuery();
    };

    if (ownerUserId !== user.id) {
      setNotificationError(tr('notifications.accountMismatch'));
      clearTargetQuery();
      return;
    }
    if (!isNotificationUuid(eventId) || !isNotificationUuid(notificationId) || !isNotificationUuid(ownerUserId)) {
      fail();
      return;
    }

    const rawOccurrence = params.get('occurrenceStart');
    const occurrenceStart = rawOccurrence ? new Date(rawOccurrence) : null;
    if (rawOccurrence && (!occurrenceStart || Number.isNaN(occurrenceStart.getTime()))) {
      fail();
      return;
    }

    (async () => {
      try {
        const eventResponse = await getApiClient().get<Event>(`/api/v1/events/${eventId}`);
        if (eventResponse.error || !eventResponse.data || eventResponse.data.id !== eventId) throw new Error('Event unavailable');
        let target = eventResponse.data;
        let usedSeriesFallback = params.get('seriesFallback') === '1';
        if (occurrenceStart) {
          const start = occurrenceStart.toISOString();
          const end = new Date(occurrenceStart.getTime() + 24 * 60 * 60_000).toISOString();
          const range = new URLSearchParams({ calendar_id: target.calendar_id, start, end });
          const occurrenceResponse = await getApiClient().get<Event[]>(`/api/v1/events?${range.toString()}`);
          if (occurrenceResponse.error || !occurrenceResponse.data) throw new Error('Occurrence unavailable');
          const exact = occurrenceResponse.data.find((item) =>
            item.id === eventId && new Date(item.start_at).toISOString() === start);
          if (exact) {
            target = exact;
            usedSeriesFallback = false;
          } else if (target.recurrence_rule || target.parent_event_id) {
            usedSeriesFallback = true;
          } else {
            throw new Error('Occurrence unavailable');
          }
        }
        if (cancelled || useAuthStore.getState().user?.id !== ownerUserId) return;
        setNotificationError(null);
        setSeriesFallback(usedSeriesFallback);
        setNotificationContext({ notificationId, ownerUserId, eventId, seriesFallback: usedSeriesFallback });
        setDetailEvent(target);
        calendarRef.current?.getApi().gotoDate(target.start_at);
      } catch {
        fail();
      } finally {
        clearTargetQuery();
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [tr, user?.id]);

  useEffect(() => {
    if (!notificationContext || !detailEvent || detailEvent.id !== notificationContext.eventId ||
        useAuthStore.getState().user?.id !== notificationContext.ownerUserId ||
        (notificationContext.seriesFallback && !seriesFallback)) return;
    if (openedNotifications.current.has(notificationContext.notificationId)) return;
    openedNotifications.current.add(notificationContext.notificationId);
    window.dispatchEvent(new CustomEvent(NOTIFICATION_OPENED_EVENT, {
      detail: {
        notificationId: notificationContext.notificationId,
        ownerUserId: notificationContext.ownerUserId,
      },
    }));
    setNotificationContext(null);
  }, [detailEvent, notificationContext, seriesFallback]);
  const displayTz = getEffectiveDisplayTz(user, viewTzOverride);
  const updateViewTz = useCallback((tz: string | null) => {
    setViewTimezoneOverride(tz);
    setViewTzOverrideState(tz);
  }, []);
  const [pendingCreate, setPendingCreate] = useState<PendingCreate | null>(null);
  const [editingEvent, setEditingEvent] = useState<Event | null>(null);
  const [conflictData, setConflictData] = useState<{
    yourChanges: Record<string, unknown>;
    serverState: Record<string, unknown>;
    baseValues: Record<string, unknown>;
  } | null>(null);
  const pendingEventMutation = useRef<PendingEventMutation | null>(null);
  const [calendarError, setCalendarError] = useState<string | null>(null);
  const [editingTask, setEditingTask] = useState<Task | null>(null);
  const [selectedPeople, setSelectedPeople] = useState<string[]>([]);
  const [peopleMatch, setPeopleMatch] = useState<'any' | 'all'>('any');
  const peopleQuery = useQuery({
    queryKey: ['people'],
    queryFn: async () => {
      const response = await getApiClient().get<Person[]>('/api/v1/people');
      if (response.error) throw new Error(response.error.message);
      return response.data ?? [];
    },
  });
  const [dateRange, setDateRange] = useState(() => {
    const now = new Date();
    return {
      start: new Date(now.getFullYear(), now.getMonth(), 1).toISOString(),
      end: new Date(now.getFullYear(), now.getMonth() + 2, 0).toISOString(),
    };
  });

  const { data: calendarsRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<CalendarFC[]>('/api/v1/calendars'),
  });

  const calendars = calendarsRes?.data ?? [];
  const calendarColorMap = Object.fromEntries(calendars.map((c) => [c.id, colorForDisplay(c.color)]));
  const calendarNameMap = Object.fromEntries(calendars.map((c) => [c.id, c.name]));
  const isCalendarVisible = useCallback((calendarId: string) => visibility[calendarId] !== false, [visibility]);
  const defaultCalendar = calendars.find((calendar) => calendar.id === user?.default_event_calendar_id);
  const preferredCalendar = defaultCalendar?.role !== 'reader' && defaultCalendar
    ? defaultCalendar
    : calendars.find((calendar) => calendar.role !== 'reader' && isCalendarVisible(calendar.id))
      ?? calendars.find((calendar) => calendar.role !== 'reader');

  const buildEventsPath = useCallback((calendarId: string, start: string, end: string) => {
    const params = new URLSearchParams({
      calendar_id: calendarId,
      start,
      end,
    });
    return `/api/v1/events?${params.toString()}`;
  }, []);

  // Fetch events for all accessible calendars
  const { data: eventsRes, error: eventsError, isPending: eventsPending } = useQuery({
    queryKey: ['events', 'all', dateRange.start, dateRange.end, calendars.map((calendar) => calendar.id), selectedPeople, peopleMatch],
    queryFn: async () => {
      if (selectedPeople.length > 0) {
        const params = new URLSearchParams({ person_ids: selectedPeople.join(','), start: dateRange.start, end: dateRange.end, match: peopleMatch });
        const response = await getApiClient().get<Event[]>(`/api/v1/events/people?${params}`);
        if (response.error) throw new Error(response.error.message);
        return response.data ?? [];
      }
      if (calendars.length === 0) return [];
      const results = await Promise.all(
        calendars.map((cal) =>
          getApiClient()
            .get<Event[]>(buildEventsPath(cal.id, dateRange.start, dateRange.end))
            .then((r) => (r.data ?? []).map((e) => ({ ...e, _calendarId: cal.id }))),
        ),
      );
      return results.flat();
    },
    enabled: selectedPeople.length > 0 || calendars.length > 0,
  });

  // Fetch tasks with due dates in the visible range (task chips in calendar)
  const { data: tasksRes } = useQuery({
    queryKey: ['tasks', { due: 'week', from: dateRange.start, to: dateRange.end }],
    queryFn: () => {
      const params = new URLSearchParams({
        due_from: dateRange.start.slice(0, 10),
        due_to: dateRange.end.slice(0, 10),
      });
      return getApiClient().get<Task[]>(`/api/v1/tasks?${params.toString()}`);
    },
  });
  const taskChips = (tasksRes?.data ?? [])
    .filter((t) => t.due_date && t.status !== 'done' && t.status !== 'cancelled')
    .filter((t) => !t.calendar_id || isCalendarVisible(t.calendar_id))
    .filter((t) => {
      const assigneeIds = t.assignee_ids?.length ? t.assignee_ids : t.assigned_to ? [t.assigned_to] : [];
      return selectedPeople.length === 0 || (peopleMatch === 'all'
        ? selectedPeople.every((id) => assigneeIds.includes(id))
        : assigneeIds.some((id) => selectedPeople.includes(id)));
    })
    .map((t) => ({
      id: `task_${taskOccurrenceKey(t)}`,
      title: `☑ ${t.title}`,
      start: t.due_date!,
      allDay: true,
      backgroundColor: '#6b7280',
      borderColor: '#6b7280',
      textColor: '#ffffff',
      classNames: ['task-chip'],
      extendedProps: { isTask: true, rawTask: t },
      startEditable: false,
      durationEditable: false,
    }));

  const rangeStart = dateRange.start.slice(0, 10);
  const rangeEnd = dateRange.end.slice(0, 10);
  const publicHolidayEvents: CalendarEvent[] = user?.public_holidays_enabled === false
    ? []
    : Array.from(
      { length: Number(rangeEnd.slice(0, 4)) - Number(rangeStart.slice(0, 4)) + 1 },
      (_, index) => Number(rangeStart.slice(0, 4)) + index,
    ).flatMap((year) => getGermanPublicHolidays(year, germanStatesForProfile(user ?? {})))
      .filter(({ date }) => date >= rangeStart && date < rangeEnd)
      .map(({ date, name }) => ({
        id: `public-holiday-${date}-${encodeURIComponent(name)}`,
        title: name,
        start: date,
        end: new Date(new Date(`${date}T00:00:00Z`).getTime() + 24 * 60 * 60_000).toISOString().slice(0, 10),
        allDay: true,
        backgroundColor: '#fef3c7',
        borderColor: '#d97706',
        textColor: '#78350f',
        classNames: ['public-holiday'],
        extendedProps: { publicHoliday: true },
        pinnedSort: 1,
        spanSort: 1,
        startEditable: false,
        durationEditable: false,
      }));

  const events: CalendarEvent[] = (eventsRes ?? [])
    .filter((event) => selectedPeople.length > 0 || isCalendarVisible(event.calendar_id))
    .map((e) => {
    const calendarId = (e as Event & { _calendarId: string })._calendarId ?? e.calendar_id;
    const color = calendarColorMap[calendarId] ?? '#2E6F40';
    const calendarName = calendarNameMap[calendarId];
    const labelColor = e.visibility === 'full' ? e.label_color : null;
    const eventColor = colorForDisplay(labelColor, color);
    const hasEventLabelColor = labelColor != null;
    const startStr = typeof e.start_at === 'string' ? e.start_at : (e.start_at as Date).toISOString();
    const endStr = typeof e.end_at === 'string' ? e.end_at : (e.end_at as Date).toISOString();
    const span = calendarDateSpan(startStr, endStr, e.all_day ? 'UTC' : displayTz);
    const promotedSpan = span.multiDay && !e.all_day && activeView !== 'timeGridDay';
    // The backend expands recurring events into multiple occurrences that all
    // share the master event's id. FullCalendar deduplicates events by `id`,
    // so we synthesize a per-occurrence id (`<id>_<startMs>`) to keep every
    // instance visible. The original event id stays intact in `extendedProps.raw`
    // for the editor dialog, PATCH/DELETE and scope handling.
    const occurrenceKey = `${e.id}_${new Date(startStr).getTime()}`;
    return {
      id: occurrenceKey,
      title: `${e.response_status === 'pending' || e.response_status === 'tentative' ? '? ' : ''}${e.pinned ? '📌 ' : ''}${e.title}`,
      start: e.all_day || promotedSpan ? span.startDate : startStr,
      end: e.all_day || promotedSpan ? span.endDateExclusive : endStr,
      allDay: e.all_day || promotedSpan,
      classNames: [
        ...(span.multiDay ? ['calendar-span'] : []),
        ...(hasEventLabelColor ? ['has-event-label-color'] : []),
      ],
      backgroundColor: eventColor,
      borderColor: hasEventLabelColor ? color : eventColor,
      textColor: getReadableTextColor(eventColor),
      // pinnedSort feeds FullCalendar's eventOrder so pinned events sort
      // first within their day (0 = pinned, 1 = not pinned).
      extendedProps: { raw: e, calendarColor: color, calendarName, pinnedSort: e.pinned ? 0 : 1, spanSort: span.multiDay ? 0 : 1, promotedSpan },
      startEditable: !promotedSpan && e.can_edit === true,
      durationEditable: !promotedSpan && e.can_edit === true,
    };
  });

  const handleSelect = useCallback(
    (arg: DateSelectArg) => {
      const cal = preferredCalendar;
      if (!cal) return;
      const tz = displayTz;
      const startHour = cal.default_event_start_hour ?? 12;
      const durationMin = cal.default_event_duration_minutes ?? 60;
      // For all-day selections from FullCalendar, anchor at the calendar's default
      // start hour in the display timezone and apply the default duration.
      if (arg.allDay) {
        const dateStr = arg.startStr.slice(0, 10);
        const startIso = wallDateToUtc(dateStr, startHour, 0, tz);
        const endIso = new Date(new Date(startIso).getTime() + durationMin * 60_000).toISOString();
        setPendingCreate({ start: startIso, end: endIso, calendarId: cal.id });
        return;
      }
      setPendingCreate({
        start: arg.startStr,
        end: arg.endStr,
        calendarId: cal.id,
      });
    },
    [displayTz, preferredCalendar],
  );

  const handleEventClick = useCallback((arg: EventClickArg) => {
    if (arg.event.extendedProps.publicHoliday) return;
    if (arg.event.extendedProps.isTask) {
      setEditingTask(arg.event.extendedProps.rawTask as Task);
      return;
    }
    const raw = arg.event.extendedProps.raw as Event;
    setDetailEvent(raw);
  }, []);

  const handleSearchSelect = useCallback((event: Event) => {
    const api = calendarRef.current?.getApi();
    if (api) {
      api.gotoDate(event.start_at);
    }
    setDetailEvent(event);
  }, []);

  const handleDatesSet = useCallback((arg: { startStr: string; endStr: string; view: { type: string } }) => {
    setDateRange({ start: arg.startStr, end: arg.endStr });
    setActiveView(arg.view.type);
  }, []);

  const invalidateEventRanges = useCallback(() => {
    queryClient.invalidateQueries({ queryKey: ["events"] });
  }, [queryClient]);

  const buildPlacementChanges = useCallback((arg: EventDropArg | EventResizeDoneArg) => {
    const raw = arg.event.extendedProps.raw as Event | undefined;
    if (!raw || arg.event.extendedProps.promotedSpan || arg.event.extendedProps.isTask) {
      return null;
    }
    const start = arg.event.start;
    if (!start) return null;

    if (arg.event.allDay) {
      const startDate = arg.event.startStr.slice(0, 10);
      const endDate = arg.event.endStr.slice(0, 10) || shiftWallDate(startDate, 1);
      return {
        start_at: wallDateToUtc(startDate, 0, 0, 'UTC'),
        end_at: wallDateToUtc(endDate, 0, 0, 'UTC'),
        all_day: true,
      };
    }

    const originalDuration = new Date(raw.end_at).getTime() - new Date(raw.start_at).getTime();
    const end = arg.event.end ?? new Date(start.getTime() + originalDuration);
    return {
      start_at: start.toISOString(),
      end_at: end.toISOString(),
      all_day: false,
    };
  }, []);

  const showEventConflict = useCallback((details: Record<string, unknown> | undefined) => {
    const conflict = details as Partial<ConflictDetails> | undefined;
    if (conflict?.your_changes && conflict.current_server_state) {
      setConflictData({
        yourChanges: conflict.your_changes,
        serverState: conflict.current_server_state,
        baseValues: (conflict.base_values as Record<string, unknown> | undefined) ?? {},
      });
      return true;
    }
    setCalendarError(tr('calendarClient.conflictRefresh'));
    return false;
  }, [tr]);

  const handleEventPlacement = useCallback(async (arg: EventDropArg | EventResizeDoneArg) => {
    const raw = arg.event.extendedProps.raw as Event | undefined;
    const changes = buildPlacementChanges(arg);
    if (!raw || !changes) {
      arg.revert();
      return;
    }

    setCalendarError(null);
    try {
      const target = eventMutationTarget(
        raw,
        raw.recurrence_rule || raw.parent_event_id ? 'this' : undefined,
      );
      const { changes: scopedChanges, baseValues } = changedEventValues(changes, {
        start_at: raw.start_at,
        end_at: raw.end_at,
        all_day: raw.all_day,
      });
      const response = await getApiClient().patch<Event>(eventMutationPath(target), {
        ...scopedChanges,
        ...(Object.keys(baseValues).length > 0 && { base_values: baseValues }),
        version: target.version,
      });
      if (response.error) {
        arg.revert();
        if (response.error.code === "CONFLICT") {
          const details = response.error.details as Partial<ConflictDetails> | undefined;
          if (details?.reason === "target_deleted") {
            pendingEventMutation.current = null;
            setCalendarError(tr('eventEditor.targetDeleted'));
            invalidateEventRanges();
            return;
          }
          pendingEventMutation.current = {
            target,
            changes: scopedChanges,
            baseValues,
          };
          showEventConflict(response.error.details);
          return;
        }
        setCalendarError(response.error.message);
        return;
      }
      invalidateEventRanges();
    } catch {
      arg.revert();
      setCalendarError(tr('calendarClient.unableSaveMovement'));
    }
  }, [buildPlacementChanges, invalidateEventRanges, showEventConflict, tr]);

  const handleKeepEventPlacement = useCallback(async () => {
    const pending = pendingEventMutation.current;
    const serverVersion = conflictData?.serverState.version;
    const serverId = conflictData?.serverState.id;
    if (!pending || !conflictData || typeof serverVersion !== "number" || typeof serverId !== "string") {
      setConflictData(null);
      return;
    }

    setCalendarError(null);
    try {
      const response = await getApiClient().patch<Event>(eventMutationPath({
        ...pending.target,
        id: serverId,
        version: serverVersion,
      }), {
        ...pending.changes,
        base_values: conflictRetryBaseValues(
          pending.changes,
          pending.baseValues,
          conflictData.serverState,
        ),
        version: serverVersion,
      });
      if (response.error) {
        if (response.error.code === "CONFLICT") {
          const details = response.error.details as Partial<ConflictDetails> | undefined;
          if (details?.reason === "target_deleted") {
            pendingEventMutation.current = null;
            setConflictData(null);
            setCalendarError(tr('eventEditor.targetDeleted'));
            invalidateEventRanges();
            return;
          }
          if (showEventConflict(response.error.details)) {
            return;
          }
        }
        pendingEventMutation.current = null;
        setConflictData(null);
        setCalendarError(response.error.message);
        return;
      }
      pendingEventMutation.current = null;
      setConflictData(null);
      invalidateEventRanges();
    } catch {
      pendingEventMutation.current = null;
      setConflictData(null);
      setCalendarError(tr('calendarClient.unableKeepChanges'));
    }
  }, [conflictData, invalidateEventRanges, showEventConflict, tr]);

  return (
    <div className="timetree-calendar bg-white rounded-lg shadow p-4">
      {notificationError && <p role="alert" className="mb-3 text-sm text-amber-800">{notificationError}</p>}
      {seriesFallback && <p role="status" className="mb-3 rounded bg-amber-50 p-2 text-sm text-amber-900">{tr('notifications.seriesFallback')}</p>}
      <fieldset className="mb-4 border-b border-gray-200 pb-3">
        <legend className="mb-2 text-sm font-semibold text-gray-800">People</legend>
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
          {(peopleQuery.data ?? []).map((person) => (
            <label key={person.id} className="flex min-w-0 items-center gap-2 text-sm text-gray-700">
              <input type="checkbox" checked={selectedPeople.includes(person.id)}
                onChange={(event) => setSelectedPeople((current) => event.target.checked ? [...current, person.id] : current.filter((id) => id !== person.id))} />
              <span className="break-words">{person.display_name}</span>
            </label>
          ))}
          <label className="flex items-center gap-2 text-xs text-gray-600">
            Match
            <select aria-label="People match" value={peopleMatch} onChange={(event) => setPeopleMatch(event.target.value as 'any' | 'all')} className="rounded border border-gray-300 px-2 py-1">
              <option value="any">Any selected person</option><option value="all">All selected people</option>
            </select>
          </label>
          <button type="button" onClick={() => setSelectedPeople([])} className="text-xs text-green-700">Show calendars</button>
        </div>
        {peopleQuery.isError && <p role="alert" className="mt-2 text-sm text-red-700">{peopleQuery.error.message}</p>}
      </fieldset>
      {eventsError && <p role="alert" className="mb-2 text-sm text-red-700">{eventsError.message}</p>}
      {eventsPending && <p role="status" className="text-sm text-gray-500">Loading events...</p>}
      {calendarError && (
        <p role="alert" className="mb-2 rounded bg-red-50 p-2 text-sm text-red-700">{calendarError}</p>
      )}
      <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
        <label className="flex items-center gap-2 text-xs text-gray-600">
          <span>{tr('calendarClient.timezone')}</span>
          <select
            value={viewTzOverride ?? '__auto__'}
            onChange={(e) => updateViewTz(e.target.value === '__auto__' ? null : e.target.value)}
            className="border border-gray-300 rounded px-2 py-1 text-xs"
            aria-label={tr('calendarClient.displayTimezone')}
          >
            <option value="__auto__">
              {tr('calendarClient.auto')} ({user?.use_browser_timezone ? getBrowserTimezone() : (user?.timezone ?? getBrowserTimezone())})
            </option>
            {TIMEZONES.includes(displayTz) || viewTzOverride ? null : (
              <option value={displayTz}>{displayTz}</option>
            )}
            {TIMEZONES.map((tz) => (
              <option key={tz} value={tz}>{tz}</option>
            ))}
          </select>
        </label>
        <div className="flex items-center gap-2">
          <EventSearch
            calendars={calendars}
            displayTz={displayTz}
            onSelect={handleSearchSelect}
          />
          <button
            onClick={() => {
              const cal = preferredCalendar;
              if (!cal) return;
              const tz = displayTz;
              const startHour = cal.default_event_start_hour ?? 12;
              const durationMin = cal.default_event_duration_minutes ?? 60;
              const today = utcToWallDate(new Date().toISOString(), tz);
              const startIso = wallDateToUtc(today, startHour, 0, tz);
              const endIso = new Date(
                new Date(startIso).getTime() + durationMin * 60_000,
              ).toISOString();
              setPendingCreate({ start: startIso, end: endIso, calendarId: cal.id });
            }}
            className="bg-green-600 text-white px-4 py-1.5 rounded text-sm hover:bg-green-700"
          >
            {tr('calendarClient.newEvent')}
          </button>
        </div>
      </div>
      <FullCalendar
        ref={calendarRef}
        plugins={[dayGridPlugin, timeGridPlugin, interactionPlugin, luxon3Plugin]}
        initialView="dayGridMonth"
        timeZone={displayTz}
        firstDay={prefs.weekStart}
        eventTimeFormat={fcFormats.eventTimeFormat}
        slotLabelFormat={fcFormats.slotLabelFormat}
        {...(fcFormats.dayHeaderFormat ? { dayHeaderFormat: fcFormats.dayHeaderFormat } : {})}
        {...(fcFormats.titleFormat ? { titleFormat: fcFormats.titleFormat } : {})}
        locale={prefs.locale}
        headerToolbar={{
          left: 'prev,next today',
          center: 'title',
          right: 'dayGridMonth,timeGridWeek,timeGridThreeDay,timeGridDay',
        }}
        buttonText={{
          today: tr('calendarClient.today'),
          month: tr('calendarClient.month'),
          week: tr('calendarClient.week'),
          day: tr('calendarClient.day'),
        }}
        views={{
          dayGridMonth: {
            dayHeaderFormat: { weekday: 'short' },
          },
          timeGridThreeDay: {
            type: 'timeGrid',
            duration: { days: 3 },
            buttonText: tr('calendarClient.threeDays'),
          },
        }}
        events={[...events, ...taskChips, ...publicHolidayEvents]}
        eventOrder="spanSort,pinnedSort,start,-duration,allDay,title"
        eventOrderStrict
        eventDisplay="block"
        nextDayThreshold="00:00:00"
        eventDidMount={({ event, el }) => {
          const raw = event.extendedProps.raw as Event | undefined;
          if (!raw) {
            if (event.extendedProps.publicHoliday) el.setAttribute('aria-label', event.title);
            return;
          }
          const formatter = new Intl.DateTimeFormat(prefs.locale, { dateStyle: 'medium', timeStyle: 'short', timeZone: displayTz });
          const calendarName = event.extendedProps.calendarName as string | undefined;
          const label = `${event.title}: ${calendarName ? `${calendarName}, ` : ''}${formatter.format(new Date(raw.start_at))} - ${formatter.format(new Date(raw.end_at))}`;
          el.title = label;
          el.setAttribute('aria-label', label);
        }}
        dayMaxEventRows={4}
        fixedWeekCount={false}
        editable
        selectable={Boolean(preferredCalendar)}
        select={handleSelect}
        eventClick={handleEventClick}
        eventDrop={handleEventPlacement}
        eventResize={handleEventPlacement}
        datesSet={handleDatesSet}
        height="auto"
      />

      {pendingCreate && (
        <EventEditorDialog
          defaultStart={pendingCreate.start}
          defaultEnd={pendingCreate.end}
          defaultCalendarId={pendingCreate.calendarId}
          calendars={calendars.filter((calendar) => calendar.role !== 'reader')}
          displayTz={displayTz}
          onClose={() => setPendingCreate(null)}
        />
      )}

      {detailEvent && !editingEvent && (
        <EventDetailDialog
          event={detailEvent}
          calendars={calendars}
          displayTz={displayTz}
          onEdit={() => {
            setEditingEvent(detailEvent);
            setDetailEvent(null);
          }}
          onClose={() => setDetailEvent(null)}
        />
      )}

      {editingEvent && (
        <EventEditorDialog
          event={editingEvent as unknown as Parameters<typeof EventEditorDialog>[0]['event']}
          calendars={calendars}
          displayTz={displayTz}
          onClose={() => setEditingEvent(null)}
        />
      )}

      {editingTask && (
        <TaskEditorDialog
          task={editingTask}
          onClose={() => setEditingTask(null)}
        />
      )}

      {conflictData && (
        <ConflictDialog
          yourChanges={conflictData.yourChanges}
          serverState={conflictData.serverState}
          onAcceptServer={() => {
            pendingEventMutation.current = null;
            setConflictData(null);
            invalidateEventRanges();
          }}
          onKeepYours={() => { void handleKeepEventPlacement(); }}
          onClose={() => {
            pendingEventMutation.current = null;
            setConflictData(null);
          }}
        />
      )}
    </div>
  );
}
