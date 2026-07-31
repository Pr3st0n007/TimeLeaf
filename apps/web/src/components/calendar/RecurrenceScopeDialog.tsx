'use client';
import { useState } from 'react';
import type { EventScope } from '@timeleaf/shared';

interface Props {
  /** Action being performed; controls the title, options and confirm-button label. */
  mode: 'save' | 'delete';
  /**
   * Whether the user is editing an override (a child of a series) rather than
   * the master series. For overrides, "this and following" is ambiguous and is
   * therefore hidden.
   */
  isOverride?: boolean;
  /**
   * Wall-clock label of the occurrence the user clicked. Shown in the option
   * labels so it's obvious which day "ab hier" refers to. Optional.
   */
  occurrenceLabel?: string;
  onConfirm: (scope: EventScope) => void;
  onCancel: () => void;
}

/**
 * Choice dialog shown when the user saves or deletes a recurring event.
 *
 * Save (3 options for masters, 2 for overrides):
 *  - this              -> "Nur diesen Termin (alle anderen bleiben unverändert)"
 *  - this_and_future   -> "Ab diesem Termin (legt eine neue Teilserie an)"
 *  - all               -> "Komplette Serie (alle vergangenen und zukünftigen)"
 *
 * Delete (2 options per user request):
 *  - this              -> "Nur diesen Termin"
 *  - all               -> "Komplette Serie"
 *
 * The labels avoid technical terms ("scope", "EXDATE", "RRULE") so the user
 * never has to think about the underlying RFC 5545 mechanics.
 */
export function RecurrenceScopeDialog({
  mode,
  isOverride = false,
  occurrenceLabel,
  onConfirm,
  onCancel,
}: Props) {
  const [scope, setScope] = useState<EventScope>('this');

  const title =
    mode === 'delete'
      ? 'Welche Termine löschen?'
      : 'Wie weit sollen die Änderungen gelten?';

  const confirmLabel = mode === 'delete' ? 'Löschen' : 'Speichern';
  const confirmClass =
    mode === 'delete'
      ? 'bg-red-600 hover:bg-red-700'
      : 'bg-green-600 hover:bg-green-700';

  // Always offer "ab diesem Termin" on save — also when the user clicked an
  // override, since the backend redirects to the parent master in that case.
  // For deletes the user explicitly requested only two choices: this one or all.
  const showThisAndFuture = mode === "save";

  const occHint = occurrenceLabel ? ` (${occurrenceLabel})` : '';

  return (
    <div className="fixed inset-0 z-[60] overflow-y-auto bg-black/40" onClick={onCancel}>
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-md p-6"
          onClick={(e) => e.stopPropagation()}
          role="dialog"
          aria-label={title}
        >
          <h2 className="font-semibold text-gray-800 text-lg mb-4">{title}</h2>

          <fieldset className="space-y-3">
            <legend className="sr-only">Auswahl</legend>

            <label className="flex items-start gap-2 cursor-pointer rounded border border-gray-200 p-3 hover:bg-gray-50">
              <input
                type="radio"
                name="recurrence-scope"
                value="this"
                checked={scope === 'this'}
                onChange={() => setScope('this')}
                className="mt-1"
              />
              <span className="text-sm">
                <span className="font-medium text-gray-800">Nur diesen Termin{occHint}</span>
                <span className="block text-xs text-gray-500 mt-0.5">
                  {mode === 'delete'
                    ? 'Alle anderen Termine der Serie bleiben unverändert.'
                    : 'Alle anderen Termine der Serie bleiben unverändert.'}
                </span>
              </span>
            </label>

            {showThisAndFuture && (
              <label className="flex items-start gap-2 cursor-pointer rounded border border-gray-200 p-3 hover:bg-gray-50">
                <input
                  type="radio"
                  name="recurrence-scope"
                  value="this_and_future"
                  checked={scope === 'this_and_future'}
                  onChange={() => setScope('this_and_future')}
                  className="mt-1"
                />
                <span className="text-sm">
                  <span className="font-medium text-gray-800">
                    Ab diesem Termin{occHint}
                  </span>
                  <span className="block text-xs text-gray-500 mt-0.5">
                    {isOverride
                      ? "Wendet die Änderung ab diesem Termin auf die zugehörige Serie an."
                      : "Legt eine neue Teilserie an. Vergangene Termine und einzeln geänderte Termine bleiben bestehen."}
                  </span>
                </span>
              </label>
            )}

            <label className="flex items-start gap-2 cursor-pointer rounded border border-gray-200 p-3 hover:bg-gray-50">
              <input
                type="radio"
                name="recurrence-scope"
                value="all"
                checked={scope === 'all'}
                onChange={() => setScope('all')}
                className="mt-1"
              />
              <span className="text-sm">
                <span className="font-medium text-gray-800">Komplette Serie</span>
                <span className="block text-xs text-gray-500 mt-0.5">
                  {mode === 'delete'
                    ? 'Löscht alle Termine der Serie – auch die einzeln geänderten.'
                    : 'Wirkt auf alle vergangenen und zukünftigen Termine.'}
                </span>
              </span>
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
