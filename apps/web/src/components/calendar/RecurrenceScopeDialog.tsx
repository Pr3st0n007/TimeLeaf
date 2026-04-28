'use client';
import { useState } from 'react';
import type { EventScope } from '@timeleaf/shared';

interface Props {
  /** Action being performed; controls the title and confirm-button label. */
  mode: 'save' | 'delete';
  /**
   * Whether the user is editing an override (a child of a series) rather than
   * the master series. For overrides, "this and following" is ambiguous and is
   * therefore hidden.
   */
  isOverride?: boolean;
  onConfirm: (scope: EventScope) => void;
  onCancel: () => void;
}

export function RecurrenceScopeDialog({ mode, isOverride = false, onConfirm, onCancel }: Props) {
  const [scope, setScope] = useState<EventScope>('this');

  const title = mode === 'delete' ? 'Serie löschen' : 'Serie bearbeiten';
  const confirmLabel = mode === 'delete' ? 'Löschen' : 'Übernehmen';
  const confirmClass =
    mode === 'delete'
      ? 'bg-red-600 hover:bg-red-700'
      : 'bg-green-600 hover:bg-green-700';

  return (
    <div
      className="fixed inset-0 z-[60] overflow-y-auto bg-black/40"
      onClick={onCancel}
    >
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-sm p-6"
          onClick={(e) => e.stopPropagation()}
          role="dialog"
          aria-label={title}
        >
          <h2 className="font-semibold text-gray-800 text-lg mb-4">{title}</h2>

          <fieldset className="space-y-2">
            <legend className="sr-only">Bereich auswählen</legend>

            <label className="flex items-start gap-2 cursor-pointer">
              <input
                type="radio"
                name="recurrence-scope"
                value="this"
                checked={scope === 'this'}
                onChange={() => setScope('this')}
                className="mt-1"
              />
              <span className="text-sm text-gray-800">Nur dieses Ereignis</span>
            </label>

            {!isOverride && (
              <label className="flex items-start gap-2 cursor-pointer">
                <input
                  type="radio"
                  name="recurrence-scope"
                  value="this_and_future"
                  checked={scope === 'this_and_future'}
                  onChange={() => setScope('this_and_future')}
                  className="mt-1"
                />
                <span className="text-sm text-gray-800">Dieses und alle folgenden</span>
              </label>
            )}

            <label className="flex items-start gap-2 cursor-pointer">
              <input
                type="radio"
                name="recurrence-scope"
                value="all"
                checked={scope === 'all'}
                onChange={() => setScope('all')}
                className="mt-1"
              />
              <span className="text-sm text-gray-800">Alle Ereignisse der Serie</span>
            </label>
          </fieldset>

          <div className="flex gap-2 pt-5">
            <button
              type="button"
              onClick={() => onConfirm(scope)}
              className={`flex-1 text-white py-2 rounded text-sm ${confirmClass}`}
            >
              {confirmLabel}
            </button>
            <button
              type="button"
              onClick={onCancel}
              className="px-4 border border-gray-300 text-gray-600 py-2 rounded text-sm hover:bg-gray-50"
            >
              Abbrechen
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
