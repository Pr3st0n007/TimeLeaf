'use client';
import { useRef, useState, useCallback, useEffect } from 'react';
import FullCalendar from '@fullcalendar/react';
import dayGridPlugin from '@fullcalendar/daygrid';
import timeGridPlugin from '@fullcalendar/timegrid';
import interactionPlugin from '@fullcalendar/interaction';
import luxon3Plugin from '@fullcalendar/luxon3';
import type { DateSelectArg, EventClickArg } from '@fullcalendar/core';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { Event, Task } from '@timeleaf/shared';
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
  getBrowserTimezone,
  getEffectiveDisplayTz,
  getViewTimezoneOverride,
  setViewTimezoneOverride,
} from '@/lib/timezones';
import { getFullCalendarFormats } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';

interface CalendarFC {
  id: string;
  name: string;
  color: string;
  owner_id: string;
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
    raw: Event;
    calendarColor: string;
  };
}

interface PendingCreate {
  start: string;
  end: string;
  calendarId: string;
}

function getReadableTextColor(color: string): string {
  const hex = color.trim().replace('#', '');
  if (!/^[0-9a-fA-F]{3}([0-9a-fA-F]{3})?$/.test(hex)) {
    return '#ffffff';
  }

  const normalized = hex.length === 3
    ? hex.split('').map((ch) => `${ch}${ch}`).join('')
    : hex;

  const r = parseInt(normalized.slice(0, 2), 16);
  const g = parseInt(normalized.slice(2, 4), 16);
  const b = parseInt(normalized.slice(4, 6), 16);
  const luminance = 0.299 * r + 0.587 * g + 0.114 * b;

  return luminance > 160 ? '#111827' : '#ffffff';
}

export function CalendarClient() {
  const calendarRef = useRef<FullCalendar>(null);
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const prefs = usePreferences();
  const fcFormats = getFullCalendarFormats(prefs.timeFormat, prefs.dateFormat);
  const [viewTzOverride, setViewTzOverrideState] = useState<string | null>(null);
  // Hydrate from LocalStorage on the client only, to avoid SSR/CSR mismatches.
  useEffect(() => {
    setViewTzOverrideState(getViewTimezoneOverride());
  }, []);
  const displayTz = getEffectiveDisplayTz(user, viewTzOverride);
  const updateViewTz = useCallback((tz: string | null) => {
    setViewTimezoneOverride(tz);
    setViewTzOverrideState(tz);
  }, []);
  const [pendingCreate, setPendingCreate] = useState<PendingCreate | null>(null);
  const [detailEvent, setDetailEvent] = useState<Event | null>(null);
  const [editingEvent, setEditingEvent] = useState<Event | null>(null);
  const [conflictData, setConflictData] = useState<{ yourChanges: Record<string, unknown>; serverState: Record<string, unknown> } | null>(null);
  const [editingTask, setEditingTask] = useState<Task | null>(null);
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
  const calendarColorMap = Object.fromEntries(calendars.map((c) => [c.id, c.color]));

  const buildEventsPath = useCallback((calendarId: string, start: string, end: string) => {
    const params = new URLSearchParams({
      calendar_id: calendarId,
      start,
      end,
    });
    return `/api/v1/events?${params.toString()}`;
  }, []);

  // Fetch events for all accessible calendars
  const { data: eventsRes } = useQuery({
    queryKey: ['events', 'all', dateRange.start, dateRange.end],
    queryFn: async () => {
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
    enabled: calendars.length > 0,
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
    .map((t) => ({
      id: `task_${t.id}`,
      title: `☑ ${t.title}`,
      start: t.due_date!,
      allDay: true,
      backgroundColor: '#6b7280',
      borderColor: '#6b7280',
      textColor: '#ffffff',
      classNames: ['task-chip'],
      extendedProps: { isTask: true, rawTask: t },
    }));

  const events: CalendarEvent[] = (eventsRes ?? []).map((e) => {
    const color = calendarColorMap[(e as Event & { _calendarId: string })._calendarId ?? e.calendar_id] ?? '#2E6F40';
    const eventColor = e.label_color ?? color;
    const startStr = typeof e.start_at === 'string' ? e.start_at : (e.start_at as Date).toISOString();
    const endStr = typeof e.end_at === 'string' ? e.end_at : (e.end_at as Date).toISOString();
    // The backend expands recurring events into multiple occurrences that all
    // share the master event's id. FullCalendar deduplicates events by `id`,
    // so we synthesize a per-occurrence id (`<id>_<startMs>`) to keep every
    // instance visible. The original event id stays intact in `extendedProps.raw`
    // for the editor dialog, PATCH/DELETE and scope handling.
    const occurrenceKey = `${e.id}_${new Date(startStr).getTime()}`;
    return {
      id: occurrenceKey,
      title: e.pinned ? `📌 ${e.title}` : e.title,
      start: startStr,
      end: endStr,
      allDay: e.all_day,
      backgroundColor: eventColor,
      borderColor: eventColor,
      textColor: getReadableTextColor(eventColor),
      // pinnedSort feeds FullCalendar's eventOrder so pinned events sort
      // first within their day (0 = pinned, 1 = not pinned).
      extendedProps: { raw: e, calendarColor: color, pinnedSort: e.pinned ? 0 : 1 },
    };
  });

  const handleSelect = useCallback(
    (arg: DateSelectArg) => {
      const cal = calendars[0];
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
    [calendars, displayTz],
  );

  const handleEventClick = useCallback((arg: EventClickArg) => {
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

  const handleDatesSet = useCallback((arg: { startStr: string; endStr: string }) => {
    setDateRange({ start: arg.startStr, end: arg.endStr });
  }, []);

  return (
    <div className="timetree-calendar bg-white rounded-lg shadow p-4">
      <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
        <label className="flex items-center gap-2 text-xs text-gray-600">
          <span>Timezone:</span>
          <select
            value={viewTzOverride ?? '__auto__'}
            onChange={(e) => updateViewTz(e.target.value === '__auto__' ? null : e.target.value)}
            className="border border-gray-300 rounded px-2 py-1 text-xs"
            aria-label="Display timezone"
          >
            <option value="__auto__">
              Auto ({user?.use_browser_timezone ? getBrowserTimezone() : (user?.timezone ?? getBrowserTimezone())})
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
              const cal = calendars[0];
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
            + New Event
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
        views={{
          timeGridThreeDay: {
            type: 'timeGrid',
            duration: { days: 3 },
            buttonText: '3 Days',
          },
        }}
        events={[...events, ...taskChips]}
        eventOrder="pinnedSort,start,-duration,allDay,title"
        eventDisplay="block"
        dayMaxEventRows={4}
        fixedWeekCount={false}
        editable={false}
        selectable={true}
        select={handleSelect}
        eventClick={handleEventClick}
        datesSet={handleDatesSet}
        height="auto"
      />

      {pendingCreate && (
        <EventEditorDialog
          defaultStart={pendingCreate.start}
          defaultEnd={pendingCreate.end}
          defaultCalendarId={pendingCreate.calendarId}
          calendars={calendars}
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
            setConflictData(null);
            queryClient.invalidateQueries({ queryKey: ['events'] });
          }}
          onKeepYours={() => setConflictData(null)}
          onClose={() => setConflictData(null)}
        />
      )}
    </div>
  );
}
