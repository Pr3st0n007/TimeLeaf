# Memo conflicts and offline replay: backend contract (#265)

This document describes the backend phase of #265. Android work is still open,
so #265 is not complete. See [Remaining Android work](#remaining-android-work).

Schema: `packages/backend/src/db/migrations/20261206_00_issue_265_memo_versioning.sql`
(mirrored in `infrastructure/postgres/init.sql`). Tests:
`packages/backend/tests/integration/memo-offline-sync.test.ts`.

## Memo text versioning

- `memos.version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1)`. The
  migration assigns version 1 to existing memos.
- The memo `version` changes only when the memo text changes or the memo is
  deleted. Comments and reactions never change it.
- Every memo DTO (list, create, update) includes `version`.

### `POST /api/v1/calendars/:calendarId/memos`

```json
{ "body": "Buy milk", "client_request_id": "<uuid, optional>" }
```

- `201` returns a memo with `version: 1`.
- If the same author repeats the request with the same `client_request_id`,
  the response is `201` with the original memo. No duplicate memo is created.
  Concurrent replays are also safe.
- If the original memo was deleted later, the replay returns `409 CONFLICT`
  with `reason: "target_deleted"`. If the key was already used in another
  calendar, the replay returns `400`.

### `PATCH /api/v1/memos/:id`

```json
{ "body": "New text", "version": 3 }
```

`version` is optional for compatibility with older clients. Offline replay must
always include it. A single atomic `UPDATE … WHERE version = $v` performs the
write; the server never merges memo text.

| Server state | Result |
| --- | --- |
| `version` matches and the text differs | `200`, `version + 1` |
| The text already equals `body` (stale or current version) | `200` with the current memo. This is not a conflict, and the version stays unchanged. |
| `version` is stale and the server text differs | `409`, `reason: "field_conflict"`, `conflicting_fields: ["body"]` |
| The memo is deleted and `version` is provided | `409`, `reason: "target_deleted"` |
| The memo is deleted and no `version` is provided (legacy) | `404` (unchanged) |

### `DELETE /api/v1/memos/:id?version=3`

The `version` query parameter is optional and must be a positive integer.
Otherwise the request returns `400`.

| Server state | Result |
| --- | --- |
| `version` matches, or no `version` is provided | `204`. Deletion increments `version`. |
| The memo is already deleted, regardless of `version` | `204`. A repeated delete is idempotent because both sides deleted the memo. |
| `version` is stale and the memo still exists | `409`, `reason: "field_conflict"`, `conflicting_fields: ["body"]` |
| The memo is deleted and the caller is neither its author nor a calendar owner | `404` |

### Conflict payload

The conflict response uses the existing `ConflictDetails` shape:

```json
{
  "data": null,
  "error": {
    "code": "CONFLICT",
    "message": "Memo text changed concurrently",
    "details": {
      "reason": "field_conflict",
      "conflicting_fields": ["body"],
      "your_changes": { "body": "Offline text", "version": 1 },
      "current_server_state": {
        "id": "…", "calendar_id": "…", "author_id": "…", "author_name": "…",
        "body": "Server text", "version": 2, "comments_count": 0,
        "created_at": "…", "updated_at": "…", "deleted": false
      }
    }
  }
}
```

For a delete, `your_changes` is `{ "delete": true, "version": n }`. For
`target_deleted`, `current_server_state` contains `deleted: true` and
`deleted_at`.

## Offline comment and reaction actions

Comments and reactions are independent and idempotent actions. They are never
compared with the memo version.

| Action | Endpoint | Retry behavior |
| --- | --- | --- |
| Create a memo comment | `POST /memos/:id/comments` `{ body, client_request_id? }` | When the same author repeats the request with the same key, the server returns the original comment. The comment is stored only once. |
| Create an event comment | `POST /events/:id/comments` `{ body, client_request_id? }` | Same behavior (already existed). |
| Create a task comment | `POST /tasks/:id/comments` `{ body, client_request_id? }` | Same behavior (new). |
| Delete a memo, event, or task comment | `DELETE …/comments/:cid` | When the original deleter repeats the request, the server returns the normal success status (`204` for memos and `200` for events and tasks). If the caller could not have deleted the comment, the server returns `404` and does not acknowledge the delete. |
| Add a memo, event, or event-comment reaction | `POST …/reactions` `{ emoji }` | The primary key is (target, user, emoji), so a reaction is never counted twice. |
| Remove a memo, event, or event-comment reaction | `DELETE …/reactions/:emoji` | Removing a reaction that is already gone succeeds and returns the current aggregate. |

A replayed comment create can return a comment that was deleted later. Event
and task comments expose `deleted_at`; memo comments return the stored row. If
the parent memo, event, or task no longer exists, the request returns
`404 RESOURCE_NOT_FOUND`. Clients should treat that response as terminal and
remove the queued action. They should not show a conflict.

## Remaining Android work

The following items are not implemented:

- Room entity/DAO for memos, including dirty flags, the cached `version`, and
  a stable local ID. Generate `client_request_id` once and persist it with the
  queued create.
- A persistent mutation queue for memo create, update, and delete operations
  that survives app restarts and replays in order. Send `version` in PATCH and
  as `?version=` in DELETE.
- Handling for `409` `field_conflict`/`target_deleted` as a real memo conflict
  that shows readable local and server text using localized strings. Coordinate
  the presentation with #264. Treat `204` on a repeated delete as a success and
  remove the cached memo.
- Offline queueing and local display of comments and reactions for memos,
  events, and tasks. Send `client_request_id` on comment creation and treat a
  repeated delete or reaction toggle as a success.
- Refresh and SSE handling that does not overwrite dirty local memos, comments,
  or reactions. See [ADR 0001](adr/0001-offline-mutation-conflicts.md).
- Android unit tests and lint for the items above.

## Open decisions

- **Required version:** Should PATCH and DELETE require `version` after Android
  ships? The field is optional now so that the current web and Android clients
  continue to work.
- **Task reactions:** Tasks have no reaction feature in the backend. The issue
  lists reactions for tasks, but adding that feature needs a product decision.
- **Deleted memo on create replay:** Replaying a create after the memo was
  deleted returns `409 target_deleted`. Is this the right result? An
  alternative is to acknowledge the replay when the same client also queued
  the delete.
- **Memo SSE:** Memo writes do not emit SSE events, and memos are not part of
  `/sync/changes`. Android must refresh memo state by polling until that is
  decided. Changing this would touch shared sync code (#270, #273, and #264
  are being worked on in parallel).
