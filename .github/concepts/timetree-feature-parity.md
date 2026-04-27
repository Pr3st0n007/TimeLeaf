# TimeLeaf — TimeTree Feature Parity Concept

> Generated: 2026-04-26  
> Status: Ready for Implementation Agent  
> Reference: Analysis of [timetreeapp.com](https://timetreeapp.com) and its support documentation

---

## 1. Executive Summary

This document defines the features that TimeTree offers for event creation and editing and specifies exactly what must be implemented in TimeLeaf to achieve feature parity. The analysis is based on live inspection of the TimeTree web app and support documentation.

**Current TimeLeaf state:** Basic event CRUD with title, all-day toggle, start/end times, location, description, raw RRULE input, and calendar selector.

**Gap:** 11 features present in TimeTree are missing from TimeLeaf's event form and surrounding UX.

---

## 2. TimeTree Feature Inventory

### 2.1 Event Creation / Editing Form Fields

TimeTree's event editor collects the following data:

| # | Field | Type | Notes |
|---|-------|------|-------|
| 1 | Title | Text (required) | Max ~200 chars |
| 2 | All-day toggle | Boolean | Hides time pickers |
| 3 | Start date + time | DateTime | Respects all-day toggle |
| 4 | End date + time | DateTime | Respects all-day toggle |
| 5 | Repeat / Recurrence | Picker | Human-friendly (daily/weekly/monthly/yearly/custom) not raw RRULE |
| 6 | Label / Color | Color picker | **Per-event** color, distinct from calendar color. Up to N named label slots per calendar |
| 7 | Location | Text | Optional |
| 8 | URL | Text (url) | Web link attached to event |
| 9 | Notes / Description | Textarea | Optional rich text |
| 10 | Alert / Reminder | Picker | Before-event offset: 5 min, 15 min, 30 min, 1 h, 1 day, etc. |
| 11 | Attending | Enum | `attending` / `keep in mind` / `not attending` — per-user per-event status |
| 12 | Attendees | Multi-select | Invite calendar members to a specific event (RSVP) |
| 13 | "Save to memo" toggle | Boolean | If enabled, saves as a dateless memo instead of a calendar event |

### 2.2 Calendar & Sharing Features (already partially implemented)

| Feature | TimeTree | TimeLeaf Status |
|---------|----------|-----------------|
| Multiple calendars per user | ✅ | ✅ Implemented |
| Calendar color | ✅ | ✅ Implemented |
| Calendar cover image | ✅ | ❌ Missing |
| Invite members via email | ✅ | ✅ Implemented |
| Owner / Member roles | ✅ | ✅ Implemented |
| Member last-active indicator | ✅ | ❌ Out of scope |
| Member attendance filter | ✅ | ❌ Phase 2 |

### 2.3 Calendar Views

| View | TimeTree | TimeLeaf Status |
|------|----------|-----------------|
| Monthly | ✅ | ✅ Implemented (FullCalendar) |
| Weekly | ✅ | ✅ Implemented |
| Day | ✅ | ✅ Implemented |
| Vertical 3-day (premium) | ✅ | ❌ Optional nice-to-have |
| Drag-and-drop event move | ✅ | ❌ Currently `editable={false}` |
| Event label colors on calendar | ✅ | ❌ Only shows calendar color |

### 2.4 Surrounding UX Features

| Feature | TimeTree | TimeLeaf Status | Priority |
|---------|----------|-----------------|----------|
| Memos (dateless notes per calendar) | ✅ | ❌ Missing | Medium |
| Activity feed (recent changes) | ✅ | ❌ Missing | Medium |
| Event search | ✅ | ❌ Missing | High |
| Event comments/reactions | ✅ | ❌ Missing | Medium |
| Copy / duplicate event | ✅ | ❌ Missing | Low |
| Event pin to top (premium equiv.) | ✅ | ❌ Missing | Low |
| File attachments (premium) | ✅ | ❌ Out of scope for MVP |

---

## 3. Implementation Plan

### 3.1 Scope Decision

This concept targets the **core missing features** that materially affect day-to-day usability:

1. **Event label/color** (per-event color label) — high impact on UX
2. **Recurrence UI** (friendly picker replacing raw RRULE input)
3. **Event reminders/alerts** (per-event reminder offset)
4. **Attending status** (per-user per-event: attending / keep in mind / not attending)
5. **URL field on events**
6. **Drag-and-drop event moving** on calendar
7. **Event search** (keyword search across events)
8. **Memos** (dateless notes per calendar)
9. **Activity feed** (audit log of calendar changes)
10. **Event comments** (members can post comments on events)
11. **Copy event** (duplicate an existing event)

---

## 4. Data Model Changes

### 4.1 Event Label (per-event color)

Add a `label_color` column to `events`. Store the hex color string directly. No separate table needed for MVP.

```sql
ALTER TABLE events ADD COLUMN label_color VARCHAR(16);
```

Display logic:
- If `label_color` is set → use it for the event chip color on calendar
- If `label_color` is null → fall back to the calendar color

### 4.2 Event Reminders

```sql
CREATE TABLE event_reminders (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id    UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  offset_min  INTEGER NOT NULL,  -- minutes before event start (e.g. 15, 60, 1440)
  sent_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (event_id, user_id, offset_min)
);

CREATE INDEX idx_event_reminders_event_id ON event_reminders(event_id);
CREATE INDEX idx_event_reminders_sent_at ON event_reminders(sent_at) WHERE sent_at IS NULL;
```

### 4.3 Attending Status

The `event_attendees` table already exists with a `response_status` column. The schema supports this — the gap is UI-only:
- Add `response_status` to the event editor and event detail view
- Values: `accepted` (attending), `tentative` (keep in mind), `declined` (not attending), `pending`

No schema change required. Extend `event_attendees` usage.

### 4.4 URL Field on Events

```sql
ALTER TABLE events ADD COLUMN url TEXT;
```

### 4.5 Event Comments

```sql
CREATE TABLE event_comments (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id    UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body        TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 2000),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at  TIMESTAMPTZ
);

CREATE INDEX idx_event_comments_event_id ON event_comments(event_id);
```

### 4.6 Memos (dateless calendar notes)

```sql
CREATE TABLE memos (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  created_by  UUID NOT NULL REFERENCES users(id),
  body        TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 4000),
  sort_order  INTEGER NOT NULL DEFAULT 0,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at  TIMESTAMPTZ
);

CREATE INDEX idx_memos_calendar_id ON memos(calendar_id);
```

### 4.7 Activity Feed

The activity feed uses the existing `notifications` table's `payload` for context but needs a dedicated view-model. For simplicity, store activity entries in a new table to decouple from push notifications:

```sql
CREATE TABLE activity_log (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id     UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  actor_id        UUID NOT NULL REFERENCES users(id),
  action          VARCHAR(32) NOT NULL,  -- 'event.created', 'event.updated', 'event.deleted', 'memo.created', etc.
  reference_type  VARCHAR(16) NOT NULL,  -- 'event', 'task', 'memo', 'member'
  reference_id    UUID NOT NULL,
  reference_title VARCHAR(200),           -- denormalized for display
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_activity_log_calendar_id_created ON activity_log(calendar_id, created_at DESC);
```

Retention: keep 14 days (matching TimeTree's behavior). Add a nightly cleanup job or use `pg_cron` / a scheduled task.

---

## 5. API Changes

### 5.1 Updated Event Schema

**`PATCH /api/v1/events/:id`** and **`POST /api/v1/events`** — add fields:

```json
{
  "label_color": "#FF6B6B",
  "url": "https://meet.google.com/xyz",
  "recurrence_rule": "FREQ=WEEKLY;BYDAY=MO",
  "reminder_offsets": [15, 1440]
}
```

`reminder_offsets` is an array of integers (minutes before start). The backend upserts rows in `event_reminders`.

### 5.2 Attending Status Endpoint

```
PUT /api/v1/events/:id/attending
Body: { "status": "accepted" | "tentative" | "declined" }
Response 200: { "event_id": "...", "user_id": "...", "response_status": "accepted" }
```

Logic:
1. Verify caller is a member of the event's calendar
2. Upsert into `event_attendees` for (event_id, current user)

### 5.3 Event Comments Endpoints

```
GET    /api/v1/events/:id/comments           → 200 array of comments
POST   /api/v1/events/:id/comments           → 201 new comment { body }
DELETE /api/v1/events/:eventId/comments/:id  → 204 soft-delete (own comments only)
```

Authorization: only calendar members can comment. Users can only delete their own comments.

### 5.4 Memos Endpoints

```
GET    /api/v1/calendars/:id/memos           → 200 array (sorted by sort_order)
POST   /api/v1/calendars/:id/memos           → 201 { body, sort_order? }
PATCH  /api/v1/calendars/:id/memos/:memoId   → 200 { body?, sort_order? }
DELETE /api/v1/calendars/:id/memos/:memoId   → 204 soft-delete
```

### 5.5 Activity Feed Endpoint

```
GET /api/v1/calendars/:id/activity?limit=50&cursor=<created_at_iso>
→ 200 { items: ActivityEntry[], next_cursor: string | null }
```

`ActivityEntry`:
```typescript
{
  id: string;
  actor: { id: string; display_name: string; avatar_url: string | null };
  action: string;        // 'event.created', 'event.updated', etc.
  reference_type: string;
  reference_id: string;
  reference_title: string;
  created_at: string;
}
```

### 5.6 Event Search Endpoint

```
GET /api/v1/events/search?q=<keyword>&calendar_ids=<csv>&from=<iso>&to=<iso>&limit=20&cursor=<id>
```

Implementation:
- Use PostgreSQL `tsvector` full-text search on `events.title || ' ' || COALESCE(events.description, '')`
- Or simpler: `ILIKE '%keyword%'` on `title` — sufficient for MVP
- Filter by `calendar_ids` (must be member of each calendar)
- Order by `start_at DESC`

Add index for search:
```sql
CREATE INDEX idx_events_title_search ON events USING gin(to_tsvector('simple', title));
```

### 5.7 Copy Event Endpoint

```
POST /api/v1/events/:id/copy
Body: { "start_at": "<iso>", "end_at": "<iso>", "calendar_id": "<uuid>" }
→ 201 new event (same title, description, label_color, location, url — new id/timestamps)
```

### 5.8 Activity Log Triggers (Backend Middleware)

Add a service-layer hook that writes to `activity_log` after every successful:
- Event create / update / delete
- Memo create / update / delete  
- Calendar member added / removed
- Task create / delete

Do this in the service layer (not DB triggers) to keep logic visible and testable.

---

## 6. Frontend Changes (Web — Next.js)

### 6.1 EventEditorDialog Enhancements

Replace / extend [apps/web/src/components/calendar/EventEditorDialog.tsx](../../apps/web/src/components/calendar/EventEditorDialog.tsx):

**New fields to add:**

| Field | Component | Notes |
|-------|-----------|-------|
| Label color | Color swatch row | Show 8 fixed colors + "custom" → `<input type="color">`. Store as `label_color` |
| URL | `<input type="url">` | Optional, validated as URL |
| Reminder | `<select>` | Options: None, 5 min, 15 min, 30 min, 1 hour, 1 day, 1 week |
| Attending status | 3-button toggle | `attending` / `keep in mind` / `not attending`. Only shown when editing an existing event |
| Recurrence | Replace raw RRULE input with `<select>` | Options: Does not repeat / Daily / Weekly (on same day) / Monthly / Yearly / Custom. "Custom" reveals raw RRULE field for power users |

**Dialog footer:**

Add "Duplicate" button for existing events → calls `POST /api/v1/events/:id/copy` with same start/end → opens editor on new event.

### 6.2 Calendar Color Display (Label Colors)

In [apps/web/src/components/CalendarClient.tsx](../../apps/web/src/components/CalendarClient.tsx), when mapping events to FullCalendar format:

```typescript
// Before:
backgroundColor: color,  // always calendar color

// After:
backgroundColor: e.label_color ?? color,  // prefer event label color
borderColor: e.label_color ?? color,
```

### 6.3 Enable Drag-and-Drop

In `CalendarClient.tsx`, change `editable={false}` → `editable={true}` and add event drop/resize handlers:

```typescript
eventDrop={async (arg) => {
  await api.patch(`/api/v1/events/${arg.event.id}`, {
    start_at: arg.event.startStr,
    end_at: arg.event.endStr,
    version: arg.event.extendedProps.raw.version,
  });
  queryClient.invalidateQueries({ queryKey: ['events'] });
}}
eventResize={/* same pattern */}
```

Show a conflict toast if the PATCH returns `409 Conflict`.

### 6.4 Event Detail Panel (New Component)

Instead of opening the editor immediately on event click, show a **read-only detail panel first** (like TimeTree). This panel contains:

- Title, date/time, location, URL (clickable link), description
- Label color chip
- Attending status buttons (accept / tentative / decline)
- Attendees list (avatars + response status)
- Comments section (thread of messages from calendar members)
- Action buttons: Edit | Duplicate | Delete

**Component:** `apps/web/src/components/calendar/EventDetailSheet.tsx` (a side sheet / drawer)

### 6.5 Event Search UI

Add a search button / `Cmd+K` shortcut that opens a search modal:

**Component:** `apps/web/src/components/calendar/EventSearchModal.tsx`

- Debounced input → `GET /api/v1/events/search?q=...`
- Results list: title, date, calendar color indicator, location snippet
- Click result → open EventDetailSheet for that event

### 6.6 Memos Page

Add a **Memos** tab/panel per calendar:

**Component:** `apps/web/src/components/calendar/MemosPanel.tsx`

- List of memos (ordered by sort_order)
- Inline add: press Enter to create new memo
- Click to edit inline
- Drag-to-reorder (or up/down arrows for simplicity)
- Delete button (trash icon on hover)

Route: accessible from calendar sidebar or dedicated `/calendar/:id/memos` page.

### 6.7 Activity Feed

**Component:** `apps/web/src/components/calendar/ActivityFeed.tsx`

- List of recent activity items with avatar, action description, timestamp
- Auto-refreshed via SSE (existing `/api/v1/sync/events` SSE) or polling every 60s
- Shown in a side panel (similar to TimeTree's "Activity" panel)

---

## 7. Android Changes

### 7.1 EventEditorScreen Enhancements

In [android/app/src/main/kotlin/com/timeleaf/](../../android/app/src/main/kotlin/com/timeleaf/), the `CreateEventUseCase` `CreateEventParams` must be extended:

```kotlin
data class CreateEventParams(
    // existing fields ...
    val labelColor: String? = null,      // NEW: hex color
    val url: String? = null,             // NEW
    val reminderOffsets: List<Int> = emptyList(), // NEW: minutes before event
    val attendingStatus: String? = null, // NEW: for edit mode
)
```

The Android event creation/edit screen should mirror the web field additions:
- Color label row (horizontal scrollable chip row with 8 preset colors)
- URL text field
- Reminder dropdown
- Attending status chips (for edit mode)
- Recurrence dropdown (replacing any raw RRULE field if present)

### 7.2 Offline Support for New Fields

The local `EventEntity` in Room must add the new columns. Migration:

```kotlin
// In AppDatabase migration
database.execSQL("ALTER TABLE events ADD COLUMN label_color TEXT")
database.execSQL("ALTER TABLE events ADD COLUMN url TEXT")
// reminder_offsets stored as JSON string or separate table
```

---

## 8. Shared Package Changes

### 8.1 Updated Event Schema (`packages/shared`)

In [packages/shared/src/schemas/event.schema.ts](../../packages/shared/src/schemas/event.schema.ts):

```typescript
export const EventSchema = z.object({
  // ... existing fields ...
  label_color: z.string().max(16).nullable().default(null),  // NEW
  url: z.string().url().nullable().default(null),             // NEW
});

export const CreateEventSchema = z.object({
  // ... existing fields ...
  label_color: z.string().max(16).optional().nullable(),
  url: z.string().url().optional().nullable(),
  reminder_offsets: z.array(z.number().int().min(0)).optional().default([]),
});

export const UpdateEventSchema = CreateEventSchema.partial().omit({ calendar_id: true }).extend({
  version: z.number().int().positive(),
});
```

### 8.2 New Schemas

Add to `packages/shared/src/schemas/`:

- `comment.schema.ts` — `CommentSchema`, `CreateCommentSchema`
- `memo.schema.ts` — `MemoSchema`, `CreateMemoSchema`, `UpdateMemoSchema`
- `activity.schema.ts` — `ActivityEntrySchema`
- `attending.schema.ts` — `AttendingStatusSchema` = `z.enum(['accepted', 'tentative', 'declined', 'pending'])`

---

## 9. Implementation Phases

### Phase 1 — Core Event Fields (2–3 days)

High priority, directly visible to users every time they create/edit an event.

**Deliverables:**
- [ ] DB migration: `label_color`, `url` on `events`
- [ ] Backend: accept and return `label_color`, `url` in create/update endpoints
- [ ] Shared: update Zod schemas
- [ ] Web: add label color picker, URL field, recurrence dropdown (replacing raw RRULE), reminder selector to EventEditorDialog
- [ ] Web: apply `label_color` to FullCalendar event chips
- [ ] Android: extend `CreateEventParams`, add fields to Room entity and UI

**Acceptance Criteria:**
- Event can be created with a custom label color; color renders on calendar chip
- Event can be saved with a URL; URL is clickable in event detail
- Recurrence picker shows human-friendly options; "Custom" still allows raw RRULE
- Reminder can be set; backend creates rows in `event_reminders`

### Phase 2 — Attending & Social Features (2–3 days)

**Deliverables:**
- [ ] Web: EventDetailSheet component (read-only panel opening on event click)
- [ ] Web: Attending status buttons in EventDetailSheet and editor
- [ ] Backend: `PUT /api/v1/events/:id/attending` endpoint
- [ ] DB migration: `event_reminders` table
- [ ] Web: Attendees list in EventDetailSheet
- [ ] Web: Enable drag-and-drop in FullCalendar with conflict handling
- [ ] Web: Copy/Duplicate event button + API endpoint

**Acceptance Criteria:**
- Member can click an event and see a detail panel before editing
- Attending status updates are visible to all calendar members in real-time (SSE)
- Dragging an event on calendar updates its times in the backend

### Phase 3 — Comments, Search & Activity (3–4 days)

**Deliverables:**
- [ ] DB migrations: `event_comments`, `activity_log`
- [ ] Backend: comment CRUD endpoints
- [ ] Backend: activity log writes (service hooks)
- [ ] Backend: `GET /api/v1/activity` per-calendar endpoint
- [ ] Backend: `GET /api/v1/events/search` with ILIKE / tsvector
- [ ] Web: Comments thread in EventDetailSheet
- [ ] Web: EventSearchModal component with keyboard shortcut
- [ ] Web: ActivityFeed panel

**Acceptance Criteria:**
- Multiple members can comment on an event; comments appear in real-time
- Search finds events by title keyword across all accessible calendars
- Activity feed shows last 50 actions in calendar (newest first)

### Phase 4 — Memos (1–2 days)

**Deliverables:**
- [ ] DB migration: `memos` table
- [ ] Backend: memos CRUD endpoints
- [ ] Web: MemosPanel component accessible from calendar view
- [ ] Android: Memos screen / section

**Acceptance Criteria:**
- Users can create, edit, reorder, and delete memos per calendar
- Memos are visible to all calendar members

---

## 10. Security Considerations

| Concern | Mitigation |
|---------|-----------|
| IDOR on comments / memos | All endpoints verify caller is a member of the target calendar (existing `requireCalendarMember` middleware pattern) |
| Mass assignment on events | Backend explicitly picks only allowed fields from request body — no spread of `req.body` |
| XSS via comment body | Server-side: stored as plain text. Frontend: render as `{comment.body}` (React auto-escapes), never `dangerouslySetInnerHTML` |
| URL field injection | Validate with Zod `z.string().url()`. Frontend: open with `rel="noopener noreferrer" target="_blank"` |
| Reminder abuse | Limit to max 3 reminder offsets per event per user |
| Activity log PII | `reference_title` stores only the event title (no PII like attendee names); actor stored by ID, resolved at read time |

---

## 11. Test Cases to Write

### Unit Tests
- `label_color` defaults to `null` when not provided in `CreateEventSchema`
- Zod rejects invalid hex in `label_color` (e.g. `"notacolor"`)
- `z.string().url()` rejects non-URL values in `url` field
- `reminder_offsets` with negative values rejected
- `AttendingStatusSchema` rejects unknown strings

### Integration Tests
- `PATCH /api/v1/events/:id` with `label_color` persists and returns in GET
- `PUT /api/v1/events/:id/attending` with non-member returns 403
- `POST /api/v1/events/:id/comments` creates comment; `GET /api/v1/events/:id/comments` returns it
- Deleting own comment succeeds; deleting another user's comment returns 403
- `GET /api/v1/events/search?q=meeting` returns only events where caller is a member

### E2E Tests (Playwright)
- Create event with label color → verify chip color matches on calendar
- Edit event → change attending to "keep in mind" → verify status shown in detail panel
- Drag event to new day → verify start/end updated in backend
- Search for event by keyword → click result → EventDetailSheet opens
- Post comment on event → second user sees comment appear

---

## 12. File Change Manifest

### New Files
```
packages/shared/src/schemas/comment.schema.ts
packages/shared/src/schemas/memo.schema.ts
packages/shared/src/schemas/activity.schema.ts
packages/shared/src/schemas/attending.schema.ts
packages/backend/src/events/comments.routes.ts
packages/backend/src/events/comments.repo.ts
packages/backend/src/events/attending.routes.ts
packages/backend/src/calendars/memos.routes.ts
packages/backend/src/calendars/memos.repo.ts
packages/backend/src/calendars/activity.routes.ts
packages/backend/src/calendars/activity.repo.ts
packages/backend/src/events/search.routes.ts
packages/backend/migrations/YYYYMMDD_event_label_url.sql
packages/backend/migrations/YYYYMMDD_event_reminders.sql
packages/backend/migrations/YYYYMMDD_event_comments.sql
packages/backend/migrations/YYYYMMDD_memos.sql
packages/backend/migrations/YYYYMMDD_activity_log.sql
apps/web/src/components/calendar/EventDetailSheet.tsx
apps/web/src/components/calendar/EventSearchModal.tsx
apps/web/src/components/calendar/MemosPanel.tsx
apps/web/src/components/calendar/ActivityFeed.tsx
apps/web/src/components/calendar/EventComments.tsx
apps/web/src/components/calendar/AttendingToggle.tsx
apps/web/src/components/calendar/LabelColorPicker.tsx
apps/web/src/components/calendar/RecurrencePicker.tsx
```

### Modified Files
```
infrastructure/postgres/init.sql                         ← add new tables
packages/shared/src/schemas/event.schema.ts              ← add label_color, url
packages/shared/src/index.ts                             ← export new schemas
packages/backend/src/events/events.routes.ts             ← add url, label_color; add copy, search, attending endpoints
packages/backend/src/events/events.repo.ts               ← add columns
packages/backend/src/events/events.service.ts            ← activity log hooks
packages/backend/src/app.ts                              ← register new route plugins
apps/web/src/components/calendar/EventEditorDialog.tsx   ← new fields (label color, url, recurrence picker, reminder)
apps/web/src/components/CalendarClient.tsx               ← label color + drag-and-drop + event click → detail sheet
android/app/src/main/kotlin/com/timeleaf/domain/usecase/CreateEventUseCase.kt ← new params
android/app/src/main/kotlin/com/timeleaf/domain/model/Event.kt                ← new fields
android/app/src/main/kotlin/com/timeleaf/data/db/entity/EventEntity.kt        ← new columns
```

---

## 13. Decision Log

| Decision | Rationale |
|----------|-----------|
| Store `label_color` as hex string on `events` directly | Simpler than a separate labels table. TimeTree allows per-calendar named label slots but for TimeLeaf MVP, free color choice is sufficient and avoids extra complexity |
| Separate `event_reminders` table (not column on events) | A user may want multiple reminders; also different users on the same event may want different reminders |
| ILIKE search before tsvector | ILIKE is simpler to implement and maintain for small-to-medium datasets (< 100k events for a self-hosted family app). Migrate to tsvector if performance becomes an issue |
| Activity log as separate table (not re-use notifications) | `notifications` is for push/browser/email dispatch. Activity feed is a different read model with different retention and query patterns |
| EventDetailSheet as read-only first step | Matches TimeTree's UX: tap to view details, then tap Edit to modify. Prevents accidental edits and adds space for comments/attendees |
| No file attachments | Premium feature in TimeTree; out of scope for self-hosted family MVP. S3/object storage setup adds significant infrastructure complexity |
