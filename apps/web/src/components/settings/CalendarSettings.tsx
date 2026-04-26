'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';

interface Calendar {
  id: string;
  name: string;
  color: string;
}

export function CalendarSettings() {
  const queryClient = useQueryClient();
  const [newName, setNewName] = useState('');
  const [newColor, setNewColor] = useState('#2E6F40');
  const [error, setError] = useState<string | null>(null);

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });

  const calendars = calRes?.data ?? [];

  const createMut = useMutation({
    mutationFn: () =>
      getApiClient().post('/api/v1/calendars', { name: newName, color: newColor }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      setNewName('');
      setError(null);
    },
    onError: () => setError('Failed to create calendar'),
  });

  return (
    <section className="bg-white rounded-xl shadow-sm border border-gray-200 p-6">
      <h2 className="text-lg font-semibold text-gray-800 mb-4">Calendars</h2>

      {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

      <ul className="space-y-2 mb-4">
        {calendars.map((cal) => (
          <li key={cal.id} className="flex items-center gap-3 py-2 border-b border-gray-100">
            <span className="w-4 h-4 rounded-full shrink-0" style={{ backgroundColor: cal.color }} />
            <span className="text-sm text-gray-800">{cal.name}</span>
          </li>
        ))}
      </ul>

      <div>
        <h3 className="text-sm font-medium text-gray-700 mb-2">Create new calendar</h3>
        <div className="flex gap-2">
          <input
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
            placeholder="Calendar name"
            className="flex-1 border border-gray-300 rounded px-3 py-2 text-sm"
          />
          <input
            type="color"
            value={newColor}
            onChange={(e) => setNewColor(e.target.value)}
            className="h-9 w-16 cursor-pointer border border-gray-300 rounded"
          />
          <button
            onClick={() => { setError(null); createMut.mutate(); }}
            disabled={!newName || createMut.isPending}
            className="bg-green-600 text-white px-4 py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
          >
            {createMut.isPending ? '…' : 'Create'}
          </button>
        </div>
      </div>
    </section>
  );
}
