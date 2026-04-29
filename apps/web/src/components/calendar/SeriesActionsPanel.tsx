'use client';
import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { wallDateToUtc } from '@/lib/timezones';

interface Props {
  /** ID of the clicked event (may be a master or an override). The backend
   * resolves the master itself. */
  eventId: string;
  displayTz: string;
  /** Default "from" date for the restore range (ISO date YYYY-MM-DD). Usually
   * the clicked occurrence's date so single-day restore is one click. */
  defaultDate: string;
  /** Called after a successful restore so the parent can refresh the calendar. */
  onChanged?: () => void;
}

type RestoreMode = 'all' | 'range' | 'single';

/**
 * Inline panel rendered below the recurrence editor. Lets the user un-delete
 * occurrences within a flexible window:
 *   - "Alle gelöschten wiederherstellen" (no bounds)
 *   - "Nur an diesem Tag" (single day)
 *   - "Im Zeitraum von … bis …" (open-ended on either side)
 *
 * Hits POST /api/v1/events/:id/restore which clears EXDATEs, restores
 * soft-deleted overrides, and extends `recurrence_until` if needed.
 */
export function SeriesActionsPanel({ eventId, displayTz, defaultDate, onChanged }: Props) {
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const [mode, setMode] = useState<RestoreMode>('single');
  const [from, setFrom] = useState(defaultDate);
  const [to, setTo] = useState(defaultDate);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const restoreMut = useMutation({
    mutationFn: async () => {
      let fromIso: string | null = null;
      let toIso: string | null = null;
      if (mode === 'single') {
        if (!from) throw new Error('Bitte ein Datum auswählen.');
        fromIso = wallDateToUtc(from, 0, 0, displayTz);
        toIso = wallDateToUtc(from, 23, 59, displayTz);
      } else if (mode === 'range') {
        fromIso = from ? wallDateToUtc(from, 0, 0, displayTz) : null;
        toIso = to ? wallDateToUtc(to, 23, 59, displayTz) : null;
        if (fromIso && toIso && fromIso > toIso) {
          throw new Error('"Bis" muss nach "Von" liegen.');
        }
      }
      // mode === 'all': both null
      const res = await getApiClient().post<unknown>(`/api/v1/events/${eventId}/restore`, {
        from: fromIso,
        to: toIso,
      });
      if (res.error) throw new Error(res.error.message);
      return res.data;
    },
    onSuccess: () => {
      setError(null);
      setSuccess('Termine wurden wiederhergestellt.');
      queryClient.invalidateQueries({ queryKey: ['events'] });
      onChanged?.();
      setTimeout(() => setSuccess(null), 4000);
    },
    onError: (err: unknown) => {
      setSuccess(null);
      setError((err as { message?: string })?.message ?? 'Wiederherstellen fehlgeschlagen.');
    },
  });

  return (
    <div className="rounded border border-gray-200 bg-gray-50 p-3 text-sm">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className="flex w-full items-center justify-between text-left text-gray-700 hover:text-gray-900"
        aria-expanded={open}
      >
        <span className="font-medium">Gelöschte Termine wiederherstellen</span>
        <span aria-hidden="true" className="text-gray-400">
          {open ? '▾' : '▸'}
        </span>
      </button>

      {open && (
        <div className="mt-3 space-y-3">
          <p className="text-xs text-gray-600">
            Stellt einzeln gelöschte Termine sowie per &quot;Komplette Serie löschen&quot;
            entfernte Folgetermine im gewählten Zeitraum wieder her.
          </p>

          <fieldset className="space-y-2">
            <label className="flex items-center gap-2 text-sm">
              <input
                type="radio"
                name="restore-mode"
                checked={mode === 'single'}
                onChange={() => setMode('single')}
              />
              <span>Nur an diesem Tag</span>
              <input
                type="date"
                value={from}
                onChange={(e) => {
                  setFrom(e.target.value);
                  setMode('single');
                }}
                className="border border-gray-300 rounded px-2 py-1 text-sm"
              />
            </label>

            <label className="flex flex-wrap items-center gap-2 text-sm">
              <input
                type="radio"
                name="restore-mode"
                checked={mode === 'range'}
                onChange={() => setMode('range')}
              />
              <span>Im Zeitraum</span>
              <span className="text-xs text-gray-500">von</span>
              <input
                type="date"
                value={from}
                onChange={(e) => {
                  setFrom(e.target.value);
                  setMode('range');
                }}
                placeholder="seit immer"
                className="border border-gray-300 rounded px-2 py-1 text-sm"
              />
              <span className="text-xs text-gray-500">bis</span>
              <input
                type="date"
                value={to}
                onChange={(e) => {
                  setTo(e.target.value);
                  setMode('range');
                }}
                placeholder="bis immer"
                className="border border-gray-300 rounded px-2 py-1 text-sm"
              />
              <span className="text-xs text-gray-500 italic">(leer = unbegrenzt)</span>
            </label>

            <label className="flex items-center gap-2 text-sm">
              <input
                type="radio"
                name="restore-mode"
                checked={mode === 'all'}
                onChange={() => setMode('all')}
              />
              <span>Alle jemals gelöschten Termine wiederherstellen</span>
            </label>
          </fieldset>

          {mode === 'range' && (
            <p className="text-xs text-gray-500">
              Lass &quot;von&quot; oder &quot;bis&quot; leer, um den Zeitraum offen zu lassen
              (seit immer / bis immer).
            </p>
          )}

          {error && <p className="text-xs text-red-600">{error}</p>}
          {success && <p className="text-xs text-green-700">{success}</p>}

          <div className="flex justify-end">
            <button
              type="button"
              onClick={() => {
                setError(null);
                if (mode === 'all') {
                  setFrom('');
                  setTo('');
                }
                restoreMut.mutate();
              }}
              disabled={restoreMut.isPending}
              className="bg-green-600 text-white px-4 py-1.5 rounded text-sm hover:bg-green-700 disabled:opacity-50"
            >
              {restoreMut.isPending ? 'Stelle wieder her…' : 'Wiederherstellen'}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
