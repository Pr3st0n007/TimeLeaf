# TimeLeaf — Concept Document

> Generated: 2026-04-26
> Status: Ready for Implementation Agent

## A — Architecture Decision

### TimeTree Benchmark (relevant MVP features)

TimeTree’s practical core for a small family/team scheduling product is not “social features”, but four operational capabilities that users feel immediately:

- Shared calendars with clear owner/member permissions.
- Fast event creation/editing from calendar views.
- Invite, accept, decline, and member management flows for shared calendars.
- A simple settings/admin surface where a calendar owner can manage name, color, members, and access.

Features such as event comments/chat, external calendar sync, or advanced scheduling polls are explicitly deferred. They are not required to close the current product gap.

### Current Gap Analysis Against The Existing Repo

| Area             | Current implementation status                                        | Missing for TimeTree-like usability                                                            |
| ---------------- | -------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| Auth             | Register/login/refresh/me exist in backend; login/register UI exists | Session bootstrap on page reload, profile/settings UI, explicit logout flow in app shell       |
| Shared calendars | Backend CRUD and invite primitives exist                             | No calendar switcher, no invite inbox, no accepted/pending member UI, no owner admin surface   |
| Calendar access  | Web loads only the first calendar returned by API                    | Multi-calendar selection, combined/shared view, color legend, per-calendar visibility toggles  |
| Event management | Backend create/update/delete exists                                  | No event create/edit dialog, no drag-select create flow, no details drawer, no delete UX       |
| User management  | Only auth user exists conceptually                                   | No user search endpoint/UI, no member directory, no remove/change-role flow                    |
| Notifications    | Backend list/read exists                                             | No notification center, no invite/reminder surface, no unread state in UI                      |
| Realtime         | SSE infra exists                                                     | No mutation broadcasts wired into user-facing flows, no query invalidation from SSE in web app |
| Android          | Skeleton navigation and sync worker exist                            | No real login/session flow, no shared calendar UX, no event create/edit UI                     |

### Assumptions (explicit)

- Initial target size: max 10 active users, light daily event/task volume.
- Primary environment: self-hosted private network; remote access via Tailscale.
- Single backend monolith is preferred over distributed services.
- Production-ready means secure auth, backups, observability, repeatable deployment, and low-ops maintenance.
- Conflict policy remains optimistic locking with explicit UI resolution; no silent overwrite.
- Full RFC5545 RRULE support remains required from V1 for recurrence.
- No Google Play Services dependency on Android.
- There is no separate system-wide super-admin role for MVP; “admin menu” means calendar-owner administration.

## ADR-001: Frontend Framework (Web)

**Status**: Accepted

**Decision**
Use Next.js (App Router) with TypeScript and TanStack Query.

**Reasoning**

- Fits the existing repository and avoids a frontend rewrite.
- Works well for an authenticated app shell with protected routes, server-side bootstrap, and client-side calendar interactions.
- TanStack Query is the correct cache boundary for calendar data, invite state, notifications, and SSE-triggered invalidation.

**Consequences**
The missing TimeTree-like UX must be implemented as feature routes and client islands inside the existing protected shell, not as isolated demo components.

## ADR-002: Backend Language and Framework

**Status**: Accepted

**Decision**
Keep the Node.js + Fastify + PostgreSQL monolith.

**Reasoning**

- The current backend already contains the right core domains: auth, calendars, events, tasks, notifications, sync.
- The missing value is not a new stack, but closing API gaps around members, user lookup, notifications, and realtime event emission.
- A single deployable service remains the lowest-risk option for self-hosting.

**Consequences**
Implementation should focus on extending existing modules with member-management and UX-supporting endpoints rather than redesigning the service boundary.

## ADR-003: Android App Strategy

**Status**: Accepted

**Decision**
Keep native Kotlin + Jetpack Compose with Room + WorkManager and UnifiedPush via self-hosted ntfy.sh.

**Reasoning**

- The existing Android structure already points to an offline-first design.
- Shared calendars and event editing on mobile are easier to stabilize with native storage and sync primitives than with a hybrid runtime.
- Android remains Phase 3; web needs to reach product parity first.

**Consequences**
The concept prioritizes backend and web feature completion before deepening Android UX.

## ADR-004: Authentication, Sessions, and Security

**Status**: Accepted

**Decision**
Keep JWT access tokens (15 min) with rotating refresh tokens (30 days), Argon2id password hashing, and httpOnly refresh cookies.

**Reasoning**

- The token model already exists and is sound for browser + Android clients.
- The real gap is session restoration in the web shell and consistent token refresh handling in Android.
- This supports secure multi-user shared calendars without introducing server session state.

**Consequences**
The web app must add a bootstrap step on protected routes to hydrate the current user from /auth/me and recover from refresh seamlessly.

## ADR-005: Calendar Admin Model

**Status**: Accepted

**Decision**
Use per-calendar owner/member administration instead of introducing a platform-wide admin panel.

**Reasoning**

- This matches the actual TimeTree usage model for families and small teams.
- The existing data model already supports owner/member roles through calendar_members.
- It keeps the MVP focused: manage members, invites, calendar metadata, and visibility from one calendar settings surface.

**Consequences**
The “admin menu” will be implemented as a calendar settings screen or drawer with owner-only actions: rename calendar, change color, invite member, remove member, transfer ownership later, and delete calendar.

## ADR-006: Realtime and Sync Strategy

**Status**: Accepted

**Decision**
Use SSE as the primary browser realtime channel, with query invalidation in web and pull-sync fallback for Android.

**Reasoning**

- The repository already contains SSE primitives and sync endpoints.
- Shared calendar collaboration only feels complete if invite acceptance, new events, and task updates appear without manual reload.
- SSE is sufficient for this scale and simpler than WebSockets.

**Consequences**
Every event/task/calendar-member mutation must emit targeted SSE notifications, and the web app must subscribe centrally in the protected shell.

## Recommended Stack Summary

| Layer              | Choice                                | Version (approx.)                      |
| ------------------ | ------------------------------------- | -------------------------------------- |
| Frontend           | Next.js + TypeScript + TanStack Query | 15.x                                   |
| Backend            | Node.js + Fastify + TypeScript        | Node 22 LTS, Fastify 5.x               |
| Database           | PostgreSQL                            | 16                                     |
| Android            | Kotlin + Jetpack Compose              | Kotlin 2.x, Compose BOM current stable |
| Reverse Proxy      | Caddy                                 | 2.8+                                   |
| Auth               | JWT + refresh rotation + Argon2id     | JWT RFC 7519                           |
| Deployment         | Docker Compose                        | v2                                     |
| Realtime           | SSE first, pull-sync fallback         | n/a                                    |
| Push Notifications | ntfy.sh (self-hosted) + UnifiedPush   | ntfy 2.x                               |

## B — Data Model

### Design Notes

- IDs are UUID (generated with pgcrypto).
- Soft delete uses deleted_at where recovery/audit value exists.
- updated_at is required on mutable tables for Android sync.
- Role model kept minimal: owner, member.
- Conflict detection: optimistic locking via `version` INTEGER on `events` and `tasks`. Client must send current `version` on PATCH; server returns 409 CONFLICT if version mismatch, including both the client's payload and the current server state. UI presents conflict resolution dialog to the user.

```sql
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    avatar_url TEXT,
    timezone VARCHAR(64) NOT NULL DEFAULT 'UTC',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE calendars (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id UUID NOT NULL REFERENCES users(id),
    name VARCHAR(120) NOT NULL,
    color VARCHAR(16) NOT NULL DEFAULT '#2E6F40',
    description TEXT,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);

CREATE TABLE calendar_members (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    calendar_id UUID NOT NULL REFERENCES calendars(id),
    user_id UUID NOT NULL REFERENCES users(id),
    role VARCHAR(16) NOT NULL CHECK (role IN ('owner', 'member')),
    invited_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    accepted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (calendar_id, user_id)
);

CREATE TABLE events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    calendar_id UUID NOT NULL REFERENCES calendars(id),
    created_by UUID NOT NULL REFERENCES users(id),
    title VARCHAR(200) NOT NULL,
    description TEXT,
    start_at TIMESTAMPTZ NOT NULL,
    end_at TIMESTAMPTZ NOT NULL,
    all_day BOOLEAN NOT NULL DEFAULT FALSE,
    location TEXT,
    -- DESIGN: Full RFC5545 RRULE string; parsed by rrule.js (backend) and rrule.js (web/Android kotlin port)
    recurrence_rule TEXT,
    recurrence_until TIMESTAMPTZ,
    parent_event_id UUID REFERENCES events(id),
    status VARCHAR(16) NOT NULL DEFAULT 'confirmed' CHECK (status IN ('confirmed', 'tentative', 'cancelled')),
    -- DESIGN: Optimistic locking token; incremented on every update
    version INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    CHECK (end_at > start_at)
);

CREATE TABLE event_attendees (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id UUID NOT NULL REFERENCES events(id),
    user_id UUID NOT NULL REFERENCES users(id),
    response_status VARCHAR(16) NOT NULL DEFAULT 'pending' CHECK (response_status IN ('accepted', 'declined', 'tentative', 'pending')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (event_id, user_id)
);

CREATE TABLE tasks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    calendar_id UUID REFERENCES calendars(id),
    created_by UUID NOT NULL REFERENCES users(id),
    assigned_to UUID REFERENCES users(id),
    title VARCHAR(200) NOT NULL,
    description TEXT,
    priority VARCHAR(16) NOT NULL DEFAULT 'medium' CHECK (priority IN ('low', 'medium', 'high', 'urgent')),
    due_date DATE,
    due_time TIME,
    status VARCHAR(20) NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'in_progress', 'done', 'cancelled')),
    linked_event_id UUID REFERENCES events(id),
    -- DESIGN: Optimistic locking token; incremented on every update
    version INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ
);

CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id),
    reference_type VARCHAR(16) NOT NULL CHECK (reference_type IN ('event', 'task')),
    reference_id UUID NOT NULL,
    type VARCHAR(16) NOT NULL CHECK (type IN ('reminder', 'invite', 'update')),
    -- DESIGN: 'push' = ntfy.sh UnifiedPush; 'browser' = Web Push API; 'email' = reserved for future use
    channel VARCHAR(16) NOT NULL CHECK (channel IN ('push', 'browser', 'email')),
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    trigger_at TIMESTAMPTZ NOT NULL,
    sent_at TIMESTAMPTZ,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE refresh_tokens (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id),
    token_hash TEXT NOT NULL UNIQUE,
    issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    user_agent TEXT,
    ip_addr INET,
    replaced_by_token_id UUID REFERENCES refresh_tokens(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Indexes
CREATE INDEX idx_calendars_owner_active ON calendars (owner_id) WHERE deleted_at IS NULL;
CREATE INDEX idx_calendar_members_user ON calendar_members (user_id);
CREATE INDEX idx_events_calendar_range_active ON events (calendar_id, start_at, end_at) WHERE deleted_at IS NULL;
CREATE INDEX idx_events_parent ON events (parent_event_id);
CREATE INDEX idx_tasks_assignee_status_active ON tasks (assigned_to, status) WHERE deleted_at IS NULL;
CREATE INDEX idx_tasks_calendar_due_active ON tasks (calendar_id, due_date) WHERE deleted_at IS NULL;
CREATE INDEX idx_notifications_user_trigger_unsent ON notifications (user_id, trigger_at) WHERE sent_at IS NULL;
CREATE INDEX idx_refresh_tokens_user_active ON refresh_tokens (user_id, expires_at) WHERE revoked_at IS NULL;
```

### ER Diagram (text)

```text
users (1) ---< calendars (N)
users (N) >---< calendar_members >--- (N) calendars
calendars (1) ---< events (N)
events (N) >---< event_attendees >--- (N) users
users (1) ---< tasks (created_by)
users (1) ---< tasks (assigned_to)
calendars (1) ---< tasks (N)
events (1) ---< tasks (linked_event_id optional)
users (1) ---< notifications (N)
users (1) ---< refresh_tokens (N)
```

## C — API Design

### Global Conventions

- Base URL: /api/v1
- Auth header: Authorization: Bearer {access_token}
- Success envelope:

```json
{
  "data": {},
  "error": null
}
```

- Error envelope:

```json
{
  "data": null,
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "Invalid request payload",
    "details": {
      "field": "email"
    }
  }
}
```

### Auth Flow

1. Register via POST /auth/register.
2. Login via POST /auth/login and receive access_token + refresh_token.
3. Use access token for API calls.
4. When expired, call POST /auth/refresh with refresh token; server rotates token and invalidates old token.
5. Logout via POST /auth/logout revoking current refresh token.

Token policy:

- Access token: 15 minutes
- Refresh token: 30 days
- Rotation: mandatory on each refresh
- Revocation: on logout, suspicious activity, or password reset

### Error Code Registry

| Code               | HTTP | Meaning                             |
| ------------------ | ---- | ----------------------------------- |
| UNAUTHORIZED       | 401  | Missing or invalid access token     |
| FORBIDDEN          | 403  | Authenticated but insufficient role |
| RESOURCE_NOT_FOUND | 404  | Resource does not exist             |
| VALIDATION_ERROR   | 422  | Invalid request body/query          |
| CONFLICT           | 409  | Conflicting state/update            |
| RATE_LIMITED       | 429  | Too many requests                   |
| INTERNAL_ERROR     | 500  | Unhandled server error              |

### Endpoints — Auth

#### POST /auth/register

**Auth**: Public

Request:

```json
{
  "email": "alice@example.com",
  "password": "S3curePass!",
  "display_name": "Alice"
}
```

Response 201:

```json
{
  "data": {
    "id": "uuid",
    "email": "alice@example.com",
    "display_name": "Alice"
  },
  "error": null
}
```

#### POST /auth/login

**Auth**: Public

Request:

```json
{
  "email": "alice@example.com",
  "password": "S3curePass!"
}
```

Response 200:

```json
{
  "data": {
    "access_token": "jwt",
    "refresh_token": "opaque-token",
    "expires_in": 900,
    "token_type": "Bearer"
  },
  "error": null
}
```

#### POST /auth/refresh

**Auth**: Public (refresh token required)

Request:

```json
{
  "refresh_token": "opaque-token"
}
```

Response 200:

```json
{
  "data": {
    "access_token": "jwt",
    "refresh_token": "rotated-opaque-token",
    "expires_in": 900
  },
  "error": null
}
```

#### POST /auth/logout

**Auth**: Required

Request:

```json
{
  "refresh_token": "opaque-token"
}
```

Response 204: no body

#### GET /auth/me

**Auth**: Required

Response 200:

```json
{
  "data": {
    "id": "uuid",
    "email": "alice@example.com",
    "display_name": "Alice",
    "timezone": "Europe/Berlin"
  },
  "error": null
}
```

### Endpoints — Calendars

#### GET /calendars

#### POST /calendars

#### GET /calendars/{id}

#### PATCH /calendars/{id}

#### DELETE /calendars/{id}

#### GET /calendars/{id}/members

#### POST /calendars/{id}/invites

#### PATCH /calendars/{id}/invites/{inviteId}

#### PATCH /calendars/{id}/members/{memberId}

#### DELETE /calendars/{id}/members/{memberId}

Purpose:

- `/calendars` powers the calendar switcher and visibility toggles.
- `/calendars/{id}/members` powers the owner admin menu and member list.
- `/calendars/{id}/invites` and `/members/*` power invite, accept, remove, and role-management flows.

Create request example:

```json
{
  "name": "Family",
  "color": "#2E6F40",
  "description": "Family schedule"
}
```

Create response 201:

```json
{
  "data": {
    "id": "uuid",
    "name": "Family",
    "role": "owner"
  },
  "error": null
}
```

List members response 200:

```json
{
  "data": {
    "calendar": {
      "id": "uuid",
      "name": "Family"
    },
    "members": [
      {
        "id": "member-uuid",
        "user_id": "user-uuid",
        "display_name": "Alice",
        "email": "alice@example.com",
        "role": "owner",
        "accepted_at": "2026-04-26T10:00:00Z"
      },
      {
        "id": "invite-uuid",
        "user_id": "user-uuid-2",
        "display_name": "Bob",
        "email": "bob@example.com",
        "role": "member",
        "accepted_at": null
      }
    ]
  },
  "error": null
}
```

Update member role request example:

```json
{
  "role": "member"
}
```

### Endpoints — Users & Profile

#### GET /users/me

#### PATCH /users/me

#### GET /users/search?query={emailOrName}

Purpose:

- `/users/me` powers profile/settings and session bootstrap.
- `/users/search` powers invite autocomplete and member assignment without exposing the full user list.

Search response 200:

```json
{
  "data": {
    "items": [
      {
        "id": "uuid",
        "display_name": "Alice",
        "email": "alice@example.com"
      }
    ]
  },
  "error": null
}
```

### Endpoints — Events

#### GET /events?calendar_id={uuid}&start={iso}&end={iso}

#### POST /events

#### GET /events/{id}

#### PATCH /events/{id}?scope=this|this_and_future|all

#### DELETE /events/{id}?scope=this|this_and_future|all

#### POST /events/{id}/attendees

#### PATCH /events/{id}/attendees/me

Create request example:

```json
{
  "calendar_id": "uuid",
  "title": "Doctor Appointment",
  "start_at": "2026-05-05T08:00:00Z",
  "end_at": "2026-05-05T09:00:00Z",
  "all_day": false,
  "recurrence_rule": "FREQ=WEEKLY;BYDAY=TU"
}
```

Create response 201:

```json
{
  "data": {
    "id": "uuid",
    "calendar_id": "uuid",
    "title": "Doctor Appointment",
    "status": "confirmed",
    "version": 1
  },
  "error": null
}
```

Update request: client must echo current `version`:

```json
{
  "title": "Updated Title",
  "version": 3
}
```

Conflict response 409 (version mismatch):

```json
{
  "data": null,
  "error": {
    "code": "CONFLICT",
    "message": "Event was modified by another user.",
    "details": {
      "your_changes": { "title": "Updated Title" },
      "current_server_state": {
        "id": "uuid",
        "title": "Other Title",
        "version": 4,
        "updated_at": "..."
      }
    }
  }
}
```

### Endpoints — Tasks

#### GET /tasks?status=open&assignee={uuid}&calendar_id={uuid}&due=today|week|overdue

#### POST /tasks

#### GET /tasks/{id}

#### PATCH /tasks/{id}

#### DELETE /tasks/{id}

Create request example:

```json
{
  "title": "Buy groceries",
  "priority": "high",
  "due_date": "2026-05-01",
  "calendar_id": "uuid",
  "linked_event_id": null
}
```

Response 201:

```json
{
  "data": {
    "id": "uuid",
    "status": "open",
    "version": 1
  },
  "error": null
}
```

Same optimistic locking applies as for events: PATCH must include `version`; mismatch returns 409 CONFLICT with current server state.

### Endpoints — Notifications

#### GET /notifications

#### PATCH /notifications/{id}/read

Response 200 example:

```json
{
  "data": {
    "items": [
      {
        "id": "uuid",
        "type": "reminder",
        "reference_type": "event",
        "trigger_at": "2026-05-01T10:00:00Z"
      }
    ]
  },
  "error": null
}
```

### Endpoints — Sync

#### GET /sync/stream

- SSE channel for event/task/notification updates.
- Auth: Bearer token in Authorization header or `?token=` query param (SSE cannot set headers in browser).
- Event names:
  - calendar_event_updated
  - task_updated
  - notification_created

#### GET /sync/changes?updated_after={iso_timestamp}

- Pull endpoint for Android offline reconnect.
- Returns changed calendars/events/tasks/notifications since timestamp.
- Response includes `version` for each entity to enable client-side conflict detection.

### Push Notifications via ntfy.sh

- Backend sends notification payloads to a self-hosted ntfy.sh instance via its HTTP API.
- Each user is assigned a unique ntfy topic (stored in users table or user_push_tokens table).
- Android app subscribes to the user's ntfy topic via UnifiedPush-compatible ntfy client.
- No Google Play Services or FCM dependency.

ntfy push example (backend → ntfy server):

```http
POST https://ntfy.{tailscale-hostname}/user-{uuid}
Authorization: Bearer {ntfy-token}
Content-Type: application/json

{ "title": "Reminder", "message": "Doctor Appointment in 15 min", "priority": 4 }
```

Sync response example:

```json
{
  "data": {
    "server_time": "2026-05-01T12:00:00Z",
    "changes": {
      "events": [],
      "tasks": [],
      "notifications": []
    }
  },
  "error": null
}
```

## D — Implementation Plan

### Phase 1: MVP Backend Closure

**Goal**: Close the backend gaps that currently block the missing TimeTree-like workflows in web and Android.
**Duration estimate**: 2-3 weeks (solo developer)
**Deliverables**:

- [ ] Add `/users/me`, `/users/search`, and `PATCH /users/me` endpoints for profile bootstrap and invite lookup
- [ ] Add calendar admin endpoints: `GET /calendars/{id}/members`, `PATCH /calendars/{id}/members/{memberId}`, `DELETE /calendars/{id}/members/{memberId}`
- [ ] Enrich invite flow so pending invites are queryable and visible without knowing raw invite IDs out of band
- [ ] Wire SSE broadcasts into calendar, event, task, invite, and notification mutations
- [ ] Ensure event create/update/delete flows support single event, recurring series, and occurrence exceptions consistently
- [ ] Harden notifications so invite, reminder, and shared-calendar updates are persisted and queryable
- [ ] Add integration tests for owner/member role transitions, invite acceptance, and shared calendar visibility

**Acceptance Criteria**:

- Owner can list members, invite users, remove members, and update member roles via API.
- Invited users can discover and accept pending calendar invites using authenticated APIs.
- Event mutations emit SSE payloads that let the web app invalidate the correct queries.
- User search is scoped and rate-limited; no unrestricted user dump endpoint exists.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Member-management API leaks too much user data | Medium | Restrict `/users/search` output to id, display_name, email and require authenticated query input |
| Invite model remains awkward for UI | Medium | Return stable invite/member DTOs with display fields and pending/accepted state |
| SSE payload design causes noisy refetches | Medium | Emit typed events by entity and calendar scope, not generic “everything changed” events |

### Phase 2: Web Frontend Parity

**Goal**: Implement the missing product surface so TimeLeaf behaves like a usable shared-calendar application instead of a backend demo.
**Duration estimate**: 3-4 weeks (solo developer)
**Deliverables**:

- [ ] Replace the minimal top nav with a protected app shell containing calendar switcher, notifications entry, profile menu, and logout
- [ ] Add calendar sidebar with owned/shared calendars, color chips, and per-calendar visibility toggles
- [ ] Implement event creation and editing dialog with title, time, all-day, description, recurrence, calendar picker, and delete controls
- [ ] Add event detail drawer with attendee list and response actions
- [ ] Implement calendar admin menu for owners: rename calendar, color, description, invite member, list members, remove member, delete calendar
- [ ] Implement invite inbox and accept/decline flow for pending shared calendars
- [ ] Add profile/settings page for display name, timezone, and account actions
- [ ] Add notification center for invite/update/reminder items with unread state
- [ ] Centralize SSE subscription in the protected layout and invalidate affected queries on incoming events

**Acceptance Criteria**:

- User can login, switch between multiple calendars, and toggle visibility of shared calendars without reloading.
- Owner can open the calendar admin menu and manage members end-to-end from the browser UI.
- User can create, edit, and delete events directly from calendar views.
- Invited user sees a pending invite, accepts it, and the shared calendar appears immediately in the sidebar.
- Browser session restores correctly on refresh using authenticated bootstrap, not only in-memory Zustand state.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| FullCalendar integration becomes state-heavy | High | Keep FullCalendar as renderer only; own dialogs, filters, and query state outside the calendar instance |
| Session state breaks on refresh | High | Bootstrap from cookie + `/auth/me` in protected shell before rendering feature pages |
| Owner/member action visibility drifts from backend authorization | Medium | Build UI visibility from server-returned role and still rely on backend checks |

### Phase 3: Android App

**Goal**: Extend the existing Android skeleton into a real companion client after the web feature set is stable.
**Duration estimate**: 4-5 weeks (solo developer)
**Deliverables**:

- [ ] Implement real login/session restore and refresh handling
- [ ] Add shared calendar list, calendar switching, and event list/day agenda flows
- [ ] Implement create/edit event screen with offline queue support
- [ ] Surface pending invites and notifications in-app
- [ ] Persist calendars/events/tasks locally with version-aware sync and conflict handling
- [ ] Subscribe to ntfy/UnifiedPush for reminders and invite notifications

**Acceptance Criteria**:

- User can login, view owned/shared calendars, and create an event from Android.
- Offline event creation syncs correctly on reconnect.
- Pending shared-calendar invites can be accepted on mobile.
- Conflict resolution matches the backend version semantics.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Mobile UX diverges from web feature model | Medium | Keep backend DTOs and action semantics identical across clients |
| Offline queue complexity grows too early | Medium | Limit offline writes to event/task CRUD first; defer member admin to online-only |
| Push behavior varies across devices | Medium | Treat push as notification layer only; app state still driven by sync APIs |

### Phase 4: Self-Hosting Deployment

**Goal**: Ship the completed shared-calendar product with safe operations, backup, monitoring, and controlled updates.
**Duration estimate**: 1 week (solo developer)
**Deliverables**:

- [ ] Production docker-compose.prod.yml with pinned image tags (backend, web, postgres, caddy, ntfy, uptime-kuma)
- [ ] Caddy config for LAN hostname and Tailscale hostname over HTTPS
- [ ] Health checks for backend, web, postgres, and ntfy
- [ ] Backup/restore scripts with retention and quarterly restore validation
- [ ] CI/CD pipeline for build, test, publish, and deploy
- [ ] Incident runbook covering auth failures, DB connectivity, disk pressure, and rollback

**Acceptance Criteria**:

- Web and backend can be updated via pinned Docker image tags without manual rebuilds on host.
- Nightly backups are created and restore cleanly.
- Monitoring detects backend outage, DB outage, and repeated container restarts.
- Rollback to the previous deployable version is documented and tested.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Local TLS trust issues on client devices | Medium | Use Caddy internal CA and document trust bootstrap once per device |
| Deploy script drifts from compose definitions | Low | Keep one production compose file and one idempotent deploy script |

## E — Project Structure

```text
timeleaf/
├── packages/
│   ├── shared/
│   │   └── src/
│   │       ├── schemas/            # zod DTOs for auth, calendars, members, events, tasks, notifications
│   │       ├── types/
│   │       └── api-client.ts
│   └── backend/
│       └── src/
│           ├── auth/
│           ├── users/              # profile + user search endpoints
│           ├── calendars/
│           ├── events/
│           ├── tasks/
│           ├── notifications/
│           ├── sync/
│           └── middleware/
├── apps/
│   └── web/
│       └── src/
│           ├── app/
│           │   ├── (auth)/
│           │   └── (protected)/
│           │       ├── calendar/   # month/week/day screens
│           │       ├── tasks/
│           │       ├── notifications/
│           │       └── settings/   # profile + calendar admin entry points
│           ├── components/
│           │   ├── app-shell/
│           │   ├── calendar/
│           │   │   ├── CalendarSidebar.tsx
│           │   │   ├── EventEditorDialog.tsx
│           │   │   ├── EventDetailsSheet.tsx
│           │   │   └── CalendarAdminSheet.tsx
│           │   ├── members/
│           │   │   ├── MemberList.tsx
│           │   │   └── UserSearchInviteForm.tsx
│           │   └── notifications/
│           │       └── NotificationInbox.tsx
│           ├── lib/
│           └── store/
├── android/
│   ├── app/
│   │   └── src/main/
│   │       ├── data/
│   │       ├── domain/
│   │       └── ui/
│   └── build.gradle.kts
├── infrastructure/
│   ├── docker-compose.yml
│   ├── docker-compose.prod.yml
│   ├── Caddyfile
│   ├── postgres/
│   │   └── init.sql
│   └── scripts/
│       ├── backup.sh
│       ├── restore.sh
│       └── deploy.sh
├── .github/
│   ├── workflows/
│   └── concepts/
├── pnpm-workspace.yaml
└── README.md
```

### Shared Code Boundaries

- `packages/shared` owns request/response contracts, zod validation schemas, enums, and API error shapes.
- `packages/backend` owns authorization, calendar membership logic, reminder generation, and sync emission.
- `apps/web` owns app shell, admin menu UX, event editor UX, and SSE-driven cache invalidation.
- `android` consumes the same HTTP contract semantics but keeps its own DTO mapping and offline storage layer.

## F — Test Strategy

### Unit Tests

- Backend: membership authorization, invite acceptance, member removal, user search scoping, recurrence expansion, token rotation.
- Web: session bootstrap logic, calendar visibility state, event form validation, role-based admin menu visibility, notification unread counters.
- Android: mutation queue merge logic, sync conflict mapping, token refresh and offline retry behavior.

### Integration Tests

- Backend API tests against PostgreSQL for auth, calendars, members, invites, events, tasks, notifications, and sync changes.
- SSE tests that verify create/update/delete operations emit the correct event type to affected users.
- Notification tests that verify invite/reminder records are persisted and retrievable per user.

### End-to-End Tests

- Web E2E with Playwright:
  - register and login
  - create a calendar
  - open the calendar admin menu
  - invite a second user
  - accept invite as second user
  - switch to shared calendar
  - create, edit, and delete an event
  - create and complete a task
  - read a notification
- Android instrumentation/E2E:
  - login and restore session
  - accept shared-calendar invite
  - create event offline and sync on reconnect

### Critical Test Cases

- Concurrent event updates from two users: stale `version` returns 409 with conflict payload.
- Recurring event exception: editing one occurrence does not rewrite the whole series.
- Offline Android sync: create task offline → sync on reconnect.
- Role enforcement: member cannot delete calendar; only owner can open destructive admin actions.
- Token refresh rotation: old refresh token is invalidated after use.
- Soft delete: deleted events do not appear in calendar views but remain in DB.
- Invite flow: second user sees pending invite, accepts it, and shared calendar appears without manual reload.
- Calendar switcher: web UI can toggle between personal and shared calendars without losing current filters.
- User management: owner can remove a member; removed member immediately loses calendar access.

### Quality Gates

- Backend integration suite must cover all owner/member permission boundaries before merge.
- Web Playwright suite must cover the full shared-calendar happy path before release.
- Android sync/conflict tests must pass before enabling mobile event editing in production.
- No critical/high security issues in dependency or container scans.

## G — Operations Strategy

### Backup Strategy

- Nightly pg_dump backup via cron container (e.g., `docker run --rm postgres:16 pg_dump ...`).
- Output: compressed `.sql.gz` files written to a local Docker volume mounted at `/backups`.
- Retention: last 7 daily backups + last 4 weekly backups; older files deleted by backup script.
- Quarterly restore drill: run restore.sh against a fresh postgres container and verify row counts.
- No encryption required (local private network); add encryption if backup location changes later.

### Update Strategy

- Continuous deployment: merges to `main` trigger GitHub Actions CI pipeline.
- CI pipeline: run tests → build Docker image → push to registry (GitHub Container Registry) with git SHA tag.
- Deploy step: SSH into host, run `deploy.sh` (pull new image → backup DB → run migrations → `docker compose up -d`).
- All image tags pinned to git SHA; no floating `latest` tags.
- Maintenance window: if migration is destructive, deploy during off-hours (nights ok per requirements).
- Rollback: `deploy.sh --rollback {prev-sha}` reverts to previous image tag and restores last backup if needed.

### Health Checks and Monitoring

- Backend endpoint: GET /health (app + DB connectivity + ntfy reachability).
- Docker HEALTHCHECK directive in backend, postgres, and ntfy services.
- Uptime Kuma (self-hosted, included in docker-compose.prod.yml) monitors:
  - HTTP: /health endpoint
  - HTTP: ntfy /v1/health endpoint
  - TCP: postgres 5432
  - TCP: Caddy 443
- Future (post-MVP): Prometheus metrics endpoint on backend + Grafana dashboard via additional compose profile.

### Logging

- Structured JSON logs across backend and reverse proxy.
- Include correlation_id, user_id (when available), request path, status, latency.
- Docker log driver limits and rotation configured to prevent disk exhaustion.

### Alerts

- Disk space usage > 80%.
- Container restart count > 3 within 15 minutes.
- DB connection failures above threshold.
- Health endpoint non-200 for > 2 minutes.

### Incident Runbook

1. Check docker compose ps for restarting/unhealthy containers.
2. Check docker compose logs backend --tail=100 for errors.
3. Check disk space with df -h.
4. Check DB readiness via docker compose exec postgres pg_isready.
5. Rollback procedure:
   - docker compose up -d --scale backend=0
   - git checkout v{prev-tag}
   - docker compose up -d

### Security Hardening Baseline

- Caddy serves on local LAN and Tailscale interface; no direct WAN port exposure.
- Strict CORS allowlist: only `https://timeleaf.local` and `https://timeleaf.{tailscale-hostname}`.
- Rate limit: login 5 req/min per IP, refresh 10 req/min per IP (Fastify rate-limit plugin).
- Store only refresh token hashes (SHA-256), never plaintext.
- Enforce secure headers at Caddy layer: HSTS, X-Frame-Options, X-Content-Type-Options.
- ntfy topics protected by access token; token never exposed to client apps directly.
- Dependency updates: automated via Dependabot or Renovate with weekly PR cadence.
- 2FA: planned for post-MVP if app is ever exposed to public internet.
