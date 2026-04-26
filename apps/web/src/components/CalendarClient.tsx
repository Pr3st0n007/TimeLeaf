'use client';
import { useRef, useState, useCallback } from 'react';
import FullCalendar from '@fullcalendar/react';
import dayGridPlugin from '@fullcalendar/daygrid';
import timeGridPlugin from '@fullcalendar/timegrid';
import interactionPlugin from '@fullcalendar/interaction';
import type { DateSelectArg, EventClickArg } from '@fullcalendar/core';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { Event } from '@timeleaf/shared';
import { EventEditorDialog } from './calendar/EventEditorDialog';
import { ConflictDialog } from './ConflictDialog';

interface CalendarFC {
  id: string;
  name: string;
  color: string;
  owner_id: string;
}

interface CalendarEvent {
  id: string;
  title: string;
  start: string;
  end: string;
  allDay: boolean;
  backgroundColor: string;
  borderColor: string;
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

export function CalendarClient() {
  const calendarRef = useRef<FullCalendar>(null);
  const queryClient = useQueryClient();
  const [pendingCreate, setPendingCreate] = useState<PendingCreate | null>(null);
  const [editingEvent, setEditingEvent] = useState<Event | null>(null);
  const [conflictData, setConflictData] = useState<{ yourChanges: Record<string, unknown>; serverState: Record<string, unknown> } | null>(null);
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
  const allEventQueries = calendars.map((cal) => ({
    queryKey: ['events', cal.id, dateRange.start, dateRange.end],
    queryFn: () => getApiClient().get<Event[]>(buildEventsPath(cal.id, dateRange.start, dateRange.end)),
  }));

  // Use first calendar for simplicity, but display all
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

  const events: CalendarEvent[] = (eventsRes ?? []).map((e) => {
    const color = calendarColorMap[(e as Event & { _calendarId: string })._calendarId ?? e.calendar_id] ?? '#2E6F40';
    return {
      id: e.id,
      title: e.title,
      start: typeof e.start_at === 'string' ? e.start_at : (e.start_at as Date).toISOString(),
      end: typeof e.end_at === 'string' ? e.end_at : (e.end_at as Date).toISOString(),
      allDay: e.all_day,
      backgroundColor: color,
      borderColor: color,
      extendedProps: { raw: e, calendarColor: color },
    };
  });

  const handleSelect = useCallback(
    (arg: DateSelectArg) => {
      setPendingCreate({
        start: arg.startStr,
        end: arg.endStr,
        calendarId: calendars[0]?.id ?? '',
      });
    },
    [calendars],
  );

  const handleEventClick = useCallback((arg: EventClickArg) => {
    const raw = arg.event.extendedProps.raw as Event;
    setEditingEvent(raw);
  }, []);

  const handleDatesSet = useCallback((arg: { startStr: string; endStr: string }) => {
    setDateRange({ start: arg.startStr, end: arg.endStr });
  }, []);

  return (
    <div className="bg-white rounded-lg shadow p-4">
      <div className="flex justify-end mb-2">
        <button
          onClick={() => {
            const now = new Date();
            const end = new Date(now.getTime() + 3600_000);
            setPendingCreate({ start: now.toISOString(), end: end.toISOString(), calendarId: calendars[0]?.id ?? '' });
          }}
          className="bg-green-600 text-white px-4 py-1.5 rounded text-sm hover:bg-green-700"
        >
          + New Event
        </button>
      </div>
      <FullCalendar
        ref={calendarRef}
        plugins={[dayGridPlugin, timeGridPlugin, interactionPlugin]}
        initialView="dayGridMonth"
        headerToolbar={{
          left: 'prev,next today',
          center: 'title',
          right: 'dayGridMonth,timeGridWeek,timeGridDay',
        }}
        events={events}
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
          onClose={() => setPendingCreate(null)}
        />
      )}

      {editingEvent && (
        <EventEditorDialog
          event={editingEvent as unknown as Parameters<typeof EventEditorDialog>[0]['event']}
          calendars={calendars}
          onClose={() => setEditingEvent(null)}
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
