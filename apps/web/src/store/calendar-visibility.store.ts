"use client";

import { create } from "zustand";
import { createJSONStorage, persist } from "zustand/middleware";

interface CalendarVisibilityState {
  visibility: Record<string, boolean>;
  isVisible: (calendarId: string) => boolean;
  toggle: (calendarId: string) => void;
}

/**
 * UI-only calendar selection. Missing ids are deliberately visible so newly
 * created or newly shared calendars never disappear before a user chooses to
 * hide them. Persisting only explicit hides keeps the stored state compact.
 */
export const useCalendarVisibilityStore = create<CalendarVisibilityState>()(
  persist(
    (set, get) => ({
      visibility: {},
      isVisible: (calendarId) => get().visibility[calendarId] !== false,
      toggle: (calendarId) => {
        set((state) => ({
          visibility: {
            ...state.visibility,
            [calendarId]: state.visibility[calendarId] === false,
          },
        }));
      },
    }),
    {
      name: "timeleaf-calendar-visibility",
      storage: createJSONStorage(() => localStorage),
      partialize: (state) => ({ visibility: state.visibility }),
    },
  ),
);
