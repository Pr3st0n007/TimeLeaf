'use client';

import { RecurrenceEditor } from './RecurrenceEditor';
import { SeriesActionsPanel } from './SeriesActionsPanel';
import type { UserDisplayPreferences } from '@/lib/usePreferences';

/**
 * Dedicated modal that hosts the recurrence editor (frequency, interval,
 * weekday picker, end condition) and — for already-saved recurring events —
 * the "restore deleted occurrences" panel.
 *
 * The recurrence rule is a controlled value managed by the parent
 * `EventEditorDialog`; this dialog only opens a focused editing surface for
 * it. Closing the dialog keeps the parent's state, so the user still has to
 * click the parent's "Save changes" button to actually persist the change.
 */
interface Props {
  recurrenceRule: string | null;
  onChangeRecurrence: (rule: string | null) => void;
  startAt: string; // wall-clock "YYYY-MM-DDTHH:mm"
  prefs: UserDisplayPreferences;
  /** Pass the saved event id (master OR override) to enable the restore
   *  panel. Omit for unsaved/new events — the panel is hidden in that case. */
  eventId?: string | null;
  displayTz: string;
  onClose: () => void;
}

export function SeriesEditorDialog({
  recurrenceRule,
  onChangeRecurrence,
  startAt,
  prefs,
  eventId,
  displayTz,
  onClose,
}: Props) {
  return (
    <div
      className="fixed inset-0 z-[55] overflow-y-auto bg-black/40"
      onClick={onClose}
    >
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-md p-6 my-4"
          onClick={(e) => e.stopPropagation()}
          role="dialog"
          aria-label="Serie bearbeiten"
        >
          <div className="flex items-center justify-between mb-4">
            <h2 className="font-semibold text-gray-800 text-lg">Serie bearbeiten</h2>
            <button
              onClick={onClose}
              className="text-gray-400 hover:text-gray-600 text-xl"
              aria-label="Schließen"
            >
              ×
            </button>
          </div>

          <div className="space-y-4">
            <RecurrenceEditor
              value={recurrenceRule}
              onChange={onChangeRecurrence}
              startAt={startAt}
              prefs={prefs}
            />

            {eventId && (
              <SeriesActionsPanel
                eventId={eventId}
                displayTz={displayTz}
                defaultDate={startAt.slice(0, 10)}
              />
            )}

            <p className="text-xs text-gray-500">
              Änderungen an der Wiederholung werden erst beim Speichern des Termins
              übernommen. „Wiederherstellen“ wirkt sofort.
            </p>

            <div className="flex justify-end">
              <button
                type="button"
                onClick={onClose}
                className="px-4 border border-gray-300 text-gray-700 py-2 rounded text-sm hover:bg-gray-50"
              >
                Fertig
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
