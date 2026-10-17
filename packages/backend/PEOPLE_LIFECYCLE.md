# People and Group Lifecycle

All endpoints require authentication and use `{ data, error }` responses.

| Endpoint | Body | Success data | Authorization |
| --- | --- | --- | --- |
| `PATCH /api/v1/people/:id` | `{ "display_name": "Name" }` | Existing `Person` shape | Profile manager; no login |
| `DELETE /api/v1/people/:id` | None | `{ "deleted": true }` | Profile manager; no login; not self |
| `PATCH /api/v1/groups/:id` | `{ "name": "Name" }` | Existing `Group` shape | Accepted group admin |
| `DELETE /api/v1/groups/:id` | None | `{ "deleted": true }` | Accepted group admin |

Names are trimmed and must contain 1-120 characters. PATCH bodies reject unknown
fields. Invalid bodies/UUIDs return 400, unauthenticated requests return 401.
Nonmanagers and missing/deleted profiles return 403. Login-backed profiles,
including self and profiles still managed after activation, return 409 for either
mutation. Missing/deleted groups, nonmembers, nonadmins, and pending admins
return 404. Instance-admin status does not override these boundaries.

## Profile Deletion

- Soft-deletes the person, retaining their ID/name for historical references.
- Removes all their group memberships, incoming/outgoing profile shares,
  manager relationships, and event-specific permission/private-note rows.
- Rejects deletion with 409 if it would remove the last accepted admin of any
  live group. A pending admin invitation does not satisfy this safeguard.
- Archives calendars owned by this no-login profile, not group calendars the
  person belongs to and not other people's personal calendars.
- Retains attendance records on surviving events as historical participation;
  the deleted person is excluded from active people/member/attendee responses.
- Leaves other members, their logins, task assignments, personal calendars,
  and data on surviving calendars unchanged.

## Group Deletion

- Soft-deletes the group and removes all accepted and pending memberships.
- Archives every currently active calendar belonging to this group. No transfer
  to the deleting admin or to individual members occurs.
- Does not delete members, managed profiles, their personal calendars, or
  calendars belonging to other groups.
- Any accepted admin may delete the entire group, including its sole admin.
  The last-admin safeguard still prevents removing/demoting the last admin of
  a surviving group; it does not block intentional whole-group deletion.

## Calendar Archival Consequences

- Soft-deletes the calendar and removes its explicit calendar memberships.
  Prior direct and derived calendar members receive access-revocation records.
- Resets affected users' event/task/memo default selections to their existing
  active personal calendars, without changing unrelated defaults.
- Deletes event reminders and notifications referencing the archived calendar,
  its events, or its tasks, preventing stale delivery. This includes related
  notification history, not just pending notifications.
- Retains events, tasks, memos, comments, attachments, task assignments, and
  other content rows without cascading deletion. They become inaccessible
  through ordinary calendar/event/task APIs because the calendar is archived.
- Emits payload-free `membership_changed` invalidations to affected users after
  deletion/group rename. Clients should refetch groups, people, calendars, and
  defaults and discard caches for calendars no longer returned. Existing sync
  changes do not provide a calendar-deletion tombstone after access revocation;
  clients must reconcile against the calendar list and request event snapshots.
- No restore API is introduced. Soft deletion preserves database history, not
  an end-user undo workflow. Profile/calendar names are not coupled: renaming
  a profile does not rename its calendars; renaming a group changes only its name.

Authorization, last-admin checks, and cleanup execute in the same transaction.
Profile mutation locks the profile against concurrent activation; group mutation
shares the group lock with membership changes and invitation acceptance.