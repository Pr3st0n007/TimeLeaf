"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { getApiClient } from "@/lib/api";
import { useState } from "react";
import { useI18n } from '@/lib/useI18n';
import { colorForDisplay } from '@/lib/colors';

interface PendingInvite {
  id: string;
  calendar_id: string;
  calendar_name: string;
  calendar_color: string;
}

interface Props {
  invites: PendingInvite[];
  onClose: () => void;
}

export function InviteInbox({ invites, onClose }: Props) {
  const queryClient = useQueryClient();
  const { tr } = useI18n();
  const [errors, setErrors] = useState<Record<string, string>>({});

  const respondMut = useMutation({
    mutationFn: async ({ calendarId, inviteId, action }: {
      calendarId: string;
      inviteId: string;
      action: "accept" | "decline";
    }) => {
      const response = await getApiClient().patch(
        `/api/v1/calendars/${calendarId}/invites/${inviteId}`,
        { action },
      );
      if (response.error) throw new Error(response.error.message);
      return response.data;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ["calendars"] });
      queryClient.invalidateQueries({ queryKey: ["calendars", "invites", "pending"] });
    },
    onError: (error: unknown, variables) => {
      const message = error instanceof Error ? error.message : tr('invites.failedRespond');
      setErrors((previous) => ({ ...previous, [variables.inviteId]: message }));
    },
  });

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-black/40" onClick={onClose}>
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="my-4 w-full max-w-sm rounded-xl bg-white p-6 shadow-xl"
          onClick={(event) => event.stopPropagation()}
          role="dialog"
          aria-label={tr('invites.pendingAria')}
        >
          <div className="mb-4 flex items-center justify-between">
            <h2 className="text-lg font-semibold text-gray-800">{tr('invites.pendingTitle')}</h2>
            <button onClick={onClose} className="text-xl text-gray-400 hover:text-gray-600" aria-label={tr('invites.closeAria')}>×</button>
          </div>

          {invites.length === 0 && (
            <p className="py-4 text-center text-sm text-gray-500">{tr('invites.none')}</p>
          )}

          <ul className="space-y-3">
            {invites.map((invite) => (
              <li key={invite.id} className="rounded-lg border border-gray-200 p-3">
                <div className="mb-2 flex items-center gap-2">
                  <span className="h-3 w-3 shrink-0 rounded-full" style={{ backgroundColor: colorForDisplay(invite.calendar_color) }} />
                  <span className="text-sm font-medium text-gray-800">{invite.calendar_name}</span>
                </div>
                {errors[invite.id] && <p className="mb-2 text-xs text-red-500">{errors[invite.id]}</p>}
                <div className="flex gap-2">
                  <button
                    onClick={() => respondMut.mutate({ calendarId: invite.calendar_id, inviteId: invite.id, action: "accept" })}
                    disabled={respondMut.isPending}
                    className="flex-1 rounded bg-green-600 py-1.5 text-sm text-white hover:bg-green-700 disabled:opacity-50"
                  >
                    {tr('invites.accept')}
                  </button>
                  <button
                    onClick={() => respondMut.mutate({ calendarId: invite.calendar_id, inviteId: invite.id, action: "decline" })}
                    disabled={respondMut.isPending}
                    className="flex-1 rounded border border-gray-300 py-1.5 text-sm text-gray-600 hover:bg-gray-50 disabled:opacity-50"
                  >
                    {tr('invites.decline')}
                  </button>
                </div>
              </li>
            ))}
          </ul>

          <button onClick={onClose} className="mt-4 w-full rounded border border-gray-200 py-2 text-sm text-gray-600 hover:bg-gray-50">
            {tr('invites.close')}
          </button>
        </div>
      </div>
    </div>
  );
}
