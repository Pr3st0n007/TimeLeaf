'use client';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useState } from 'react';

interface PendingInvite {
  id: string;
  calendar_id?: string;
  calendar_name: string;
  calendar_color: string;
}

interface Props {
  invites: PendingInvite[];
  onClose: () => void;
}

export function InviteInbox({ invites, onClose }: Props) {
  const queryClient = useQueryClient();
  const [errors, setErrors] = useState<Record<string, string>>({});

  const respondMut = useMutation({
    mutationFn: ({ calendarId, inviteId, action }: { calendarId: string; inviteId: string; action: 'accept' | 'decline' }) =>
      getApiClient().patch(`/api/v1/calendars/${calendarId}/invites/${inviteId}`, { action }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      queryClient.invalidateQueries({ queryKey: ['calendars', 'invites', 'pending'] });
    },
    onError: (err: unknown, vars) => {
      setErrors((prev) => ({ ...prev, [vars.inviteId]: 'Failed to respond. Please try again.' }));
    },
  });

  // Extract calendar_id from payload if not directly available
  function getCalendarId(invite: PendingInvite): string {
    return invite.calendar_id ?? (invite as unknown as { calendar_id: string }).calendar_id ?? '';
  }

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-black/40" onClick={onClose}>
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-sm p-6 my-4"
          onClick={(e) => e.stopPropagation()}
        >
        <div className="flex items-center justify-between mb-4">
          <h2 className="font-semibold text-gray-800 text-lg">Pending Invites</h2>
          <button onClick={onClose} className="text-gray-400 hover:text-gray-600 text-xl">×</button>
        </div>

        {invites.length === 0 && (
          <p className="text-gray-500 text-sm text-center py-4">No pending invites</p>
        )}

        <ul className="space-y-3">
          {invites.map((invite) => (
            <li key={invite.id} className="border border-gray-200 rounded-lg p-3">
              <div className="flex items-center gap-2 mb-2">
                <span
                  className="w-3 h-3 rounded-full shrink-0"
                  style={{ backgroundColor: invite.calendar_color }}
                />
                <span className="font-medium text-gray-800 text-sm">{invite.calendar_name}</span>
              </div>
              {errors[invite.id] && <p className="text-red-500 text-xs mb-2">{errors[invite.id]}</p>}
              <div className="flex gap-2">
                <button
                  onClick={() =>
                    respondMut.mutate({ calendarId: getCalendarId(invite), inviteId: invite.id, action: 'accept' })
                  }
                  disabled={respondMut.isPending}
                  className="flex-1 bg-green-600 text-white py-1.5 rounded text-sm hover:bg-green-700 disabled:opacity-50"
                >
                  Accept
                </button>
                <button
                  onClick={() =>
                    respondMut.mutate({ calendarId: getCalendarId(invite), inviteId: invite.id, action: 'decline' })
                  }
                  disabled={respondMut.isPending}
                  className="flex-1 border border-gray-300 text-gray-600 py-1.5 rounded text-sm hover:bg-gray-50 disabled:opacity-50"
                >
                  Decline
                </button>
              </div>
            </li>
          ))}
        </ul>

        <button
          onClick={onClose}
          className="mt-4 w-full border border-gray-200 text-gray-600 py-2 rounded text-sm hover:bg-gray-50"
        >
          Close
        </button>
        </div>
      </div>
    </div>
  );
}
