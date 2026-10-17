# People and Group Lifecycle

All endpoints require authentication and use `{ data, error }` responses.

| Endpoint | Body | Success data | Authorization |
| --- | --- | --- | --- |
| `PATCH /api/v1/people/:id` | `{ "display_name": "Name" }` | Existing `Person` shape | Profile manager; no login |
| `DELETE /api/v1/people/:id` | None | `{ "deleted": true }` | Profile manager; no login; not self |
| `GET /api/v1/people/:id/managers` | None | `PersonManager[]`: `{ manager_id, display_name, can_revoke }` | Current profile manager or implicit login self |
| `DELETE /api/v1/people/:id/managers/:managerId` | None | `{ "deleted": true }` | Current profile manager or implicit login self |
| `PATCH /api/v1/groups/:id` | `{ "name": "Name" }` | Existing `Group` shape | Accepted group admin |
| `DELETE /api/v1/groups/:id` | None | `{ "deleted": true }` | Accepted group admin |

Names are trimmed and must contain 1-120 characters. PATCH bodies reject unknown
fields. Invalid bodies/UUIDs return 400, unauthenticated requests return 401.
Nonmanagers and missing/deleted profiles return 403. Login-backed profiles,
including self and profiles still managed after activation, return 409 for either
mutation. Missing/deleted groups, nonmembers, nonadmins, and pending admins
return 404. Instance-admin status does not override these boundaries.

## Manager Delegation

- Listing returns explicit grants only; a login-backed profile implicitly manages
  itself even when this array is empty. Manager IDs must identify login users.
- Any current manager may revoke another delegated manager or itself. The
  creator's original grant is never revocable here: use the existing release
  flow after activation. A released creator cannot be regranted management.
- `can_revoke` is false for the creator and for the last manager of a no-login
  profile. Removing either returns 409; a missing grant returns 404. Invalid IDs
  return 400, missing authentication 401, and nonmanagers/missing profiles 403.
- Grant, list and revoke lock the profile and check current authorization under
  that lock. Concurrent revocations cannot strand a no-login profile or let a
  revoked actor regrant management after an earlier authorization check.
- Revocation removes only management-derived access. Independent calendar/group
  memberships, profile shares, event permissions and attendance remain intact.
  Invalid defaults fall back to the user's personal calendar; inaccessible
  reminders and stale notifications are removed without deleting content.
- Calendar revocations are recorded only where no independent calendar or event
  visibility remains. Regrant clears revocations on the profile's calendars and
  restores derived access, but not canceled reminders or previous defaults.
- Affected real users receive payload-free `membership_changed` SSE events after
  commit. Clients must refetch people/managers/calendars/defaults and reconcile an
  event snapshot to remove event-only access lost on surviving calendars.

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