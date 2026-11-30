# Notification backend client handoff

Backend support in the combined `#168` / `#176` Wave 1 track projects
calendar-invitation notifications with `invitation_outcome`:
`pending`, `accepted`, `declined`, `withdrawn`, `deleted_calendar`, or `unknown`.
Resolved outcomes also set `target_unavailable: true`. `unknown` is deliberately
conservative and must not be replaced with a specific reason on the client.

Connected clients receive recipient-scoped `notification_created` messages for:

- newly persisted inbox notifications;
- invitation outcome transitions;
- notification read/read-all changes; and
- reminders becoming visible for dispatch.

The message may contain an invalidation-only payload. Clients must therefore
refresh notification state rather than requiring an embedded notification DTO.
The notification listing and `/api/v1/sync/changes` endpoints remain the startup
and reconnect recovery sources; changes to `read_at` and outcome projections are
included by `updated_at`.

## Deferred client work

- Android must keep the user in the inbox for a resolved invitation and render
  the localized outcome from `invitation_outcome`, with `unknown` as a neutral
  fallback.
- Android system-notification intents must route resolved invitations to the
  inbox, including cold-start navigation.
- Android and web must derive an unread indicator from `read_at === null`;
  opening the inbox must not mark notifications read.
- Android and web must refresh unread state and inbox content after
  `notification_created` and after reconnect/start recovery.
- The entry-point indicator is a dot without a count; counts may remain inside
  the open inbox.
- Clients must preserve category, recipient, authorization, and push-preference
  behavior. Push delivery is not a prerequisite for inbox visibility.

No client UI is changed by this backend-only track. Issues `#168` and `#176`
remain open until that deferred client work is separately implemented and
accepted.

## Push tags and the Android notification model

Push payloads stay generic (no titles); the client renders text from the
notification `type`. Tags identify the inbox row and its target:
`notification:<id>`, `account:<userId>`, `type:<type>`, `target:<event|task|calendar>`,
`<target>:<id>`, `invite:<memberId>`, `occurrence:<ISO>` (events only), and
`trigger:<ISO>`.

`trigger` is sent only for per-item reminders (`type:reminder` with
`payload.offset_min`) and holds the scheduled trigger instant. Android also
schedules these reminders locally, and uses target + trigger to show a reminder
once regardless of whether the alarm or the push arrives first. Clients must
ignore unknown tags.

On Android the inbox is the source of truth for read state. Reading an entry
(in the app, on another device, or by opening its target) removes its system
notification; dismissing a system notification does not mark the entry read.
