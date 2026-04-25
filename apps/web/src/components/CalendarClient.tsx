'use client';
import { useRef } from 'react';
import FullCalendar from '@fullcalendar/react';
import dayGridPlugin from '@fullcalendar/daygrid';
import timeGridPlugin from '@fullcalendar/timegrid';
import interactionPlugin from '@fullcalendar/interaction';
import { useQuery } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { Event } from '@timeleaf/shared';

interface CalendarEvent {
  id: string;
  title: string;
  start: string;
  end: string;
  allDay: boolean;
}

export function CalendarClient() {
  const calendarRef = useRef<FullCalendar>(null);

  const { data: calendarsRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<{ id: string; name: string }[]>('/api/v1/calendars'),
  });

  const calendarId = calendarsRes?.data?.[0]?.id;

  const now = new Date();
  const start = new Date(now.getFullYear(), now.getMonth(), 1).toISOString();
  const end = new Date(now.getFullYear(), now.getMonth() + 2, 0).toISOString();

  const { data: eventsRes } = useQuery({
    queryKey: ['events', calendarId, start, end],
    queryFn: () =>
      calendarId
        ? getApiClient().get<Event[]>(`/api/v1/events?calendar_id=${calendarId}&start=${start}&end=${end}`)
        : Promise.resolve({ data: [], error: null }),
    enabled: !!calendarId,
  });

  const events: CalendarEvent[] = (eventsRes?.data ?? []).map((e) => ({
    id: e.id,
    title: e.title,
    start: e.start_at,
    end: e.end_at,
    allDay: e.all_day,
  }));

  return (
    <div className="bg-white rounded-lg shadow p-4">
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
        editable={true}
        selectable={true}
        height="auto"
      />
    </div>
  );
}
