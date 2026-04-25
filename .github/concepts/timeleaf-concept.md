# TimeLeaf — Concept Document
> Generated: 2026-04-25
> Status: Ready for Implementation Agent

## A — Architecture Decision

### Assumptions (explicit)
- Initial target size: max 10 active users, ~2 events + ~2 tasks per day — very light load.
- Primary environment: local network (no Tailscale needed for in-home access); Tailscale used exclusively for remote access from outside the home network.
- Single backend service (monolith) is preferred over distributed services.
- Production-ready means: secure auth, observability, backups, repeatable deployment, and incident handling.
- No Google/Play services dependency: Android app distributed via APK sideload, push via self-hosted ntfy.sh.
- Conflict policy: optimistic locking with visible conflict warnings in UI — not silent last-write-wins.
- Full RFC5545 RRULE support required from V1.
- 2FA is explicitly out of scope for MVP (private network access via Tailscale is the security boundary).
- No GDPR/compliance requirements.
- Solo developer, continuous deployment model.

## ADR-001: Frontend Framework (Web)

**Status**: Accepted

**Context**
TimeLeaf needs a modern, fast web UI with calendar-heavy interactions, authentication flows, and robust ecosystem support for long-term maintenance.

**Decision**
Use Next.js (App Router) with TypeScript.

**Reasoning**
- Strong ecosystem and production maturity for auth, routing, and data fetching.
- Excellent developer productivity for a small team.
- Supports server-rendered pages where useful (auth/session bootstrap), while preserving SPA-like UX for calendar/task interactions.
- Tight TypeScript fit with shared API contracts and validation schemas.

**Alternatives Considered**

| Option | Pros | Cons |
|--------|------|------|
| React + Vite | Lean and fast dev setup | More manual architecture decisions and integrations |
| SvelteKit | Very good DX and performance | Smaller ecosystem and hiring pool |
| Vue/Nuxt | Mature framework | Less direct alignment with planned TS-centric shared packages |

**Consequences**
Next.js conventions shape the web app architecture and simplify long-term maintenance, but require discipline for server/client boundary management.

## ADR-002: Backend Language and Framework

**Status**: Accepted

**Context**
The backend must provide REST APIs, auth, sync endpoints, role checks, and reliable operations in Docker with low operational complexity.

**Decision**
Use Node.js (TypeScript) with Fastify.

**Reasoning**
- Shared TypeScript types with web layer reduce contract drift.
- Fastify offers strong performance, schema-first validation, and low overhead.
- Broad ecosystem for JWT, PostgreSQL, and structured logging.
- Faster iteration speed for MVP and post-MVP enhancements.

**Alternatives Considered**

| Option | Pros | Cons |
|--------|------|------|
| Go + Fiber/Chi | Excellent runtime efficiency, small images | Separate language stack reduces shared typing and increases dev overhead |
| Python + FastAPI | Very productive API development | Weaker direct code sharing with web TypeScript stack |

**Consequences**
Single-language TS stack improves speed and consistency; runtime footprint remains acceptable for self-hosted usage.

## ADR-003: Android App Strategy

**Status**: Accepted

**Context**
Android app requires offline-first behavior, local caching, background sync, and push notifications. No Google Play Store distribution; app is sideloaded as APK. No Google/Firebase dependency allowed.

**Decision**
Use native Kotlin + Jetpack Compose. Distribute as APK sideload. Push notifications via UnifiedPush + self-hosted ntfy.sh.

**Reasoning**
- Best native fit for offline-first architecture with Room + WorkManager.
- Strong support for background jobs, notification channels, and battery-aware sync.
- UnifiedPush + ntfy.sh is the established Google-free push path for self-hosted Android apps.
- APK sideload removes Play Store dependency and signing overhead entirely for MVP.

**Alternatives Considered**

| Option | Pros | Cons |
|--------|------|------|
| Flutter | Shared UI possibility, fast UI iteration | Additional language/runtime; more complexity for deep Android integrations |
| React Native | JS/TS familiarity | Bridge/architecture overhead for heavy offline-sync scenarios |

**Consequences**
Android code is separate from web UI, but reliability for offline-first and device integrations is significantly stronger. No Play Store means manual APK distribution per update.

## ADR-004: Authentication and Session Security

**Status**: Accepted

**Context**
App needs secure login for self-hosting, support short-lived API access, and safe session continuation.

**Decision**
Use JWT access tokens (15 min) + rotating refresh tokens (30 days), Argon2id password hashing.

**Reasoning**
- Stateless access validation simplifies API scaling and container restarts.
- Refresh token rotation limits replay exposure.
- Argon2id is a strong and modern password hashing strategy.
- Clear audit/revocation model via refresh token table.

**Alternatives Considered**

| Option | Pros | Cons |
|--------|------|------|
| Cookie sessions | Simpler browser handling | Harder mobile/API usage consistency and cluster/session management |
| Long-lived JWT only | Very simple implementation | Higher security risk and weak revocation model |

**Consequences**
Requires careful token lifecycle implementation and secure storage on clients, but yields robust security baseline for production.

## ADR-005: Infrastructure and Deployment

**Status**: Accepted

**Context**
Deployment target is self-hosted private environment with low ops overhead and reliable HTTPS routing.

**Decision**
Use Docker Compose + Caddy reverse proxy + PostgreSQL 16.

**Reasoning**
- Compose is sufficient and pragmatic for this scale.
- Caddy provides simple configuration and automatic HTTPS (including internal cert workflows where applicable).
- PostgreSQL is proven for relational calendar/task workloads and transactional integrity.
- Keeps operations simple while production-safe.

**Alternatives Considered**

| Option | Pros | Cons |
|--------|------|------|
| Nginx | Very flexible and widely known | More manual TLS/config complexity than Caddy |
| Kubernetes | High scalability tooling | Significant overengineering for this scope |

**Consequences**
Easy reproducible deployment and maintenance; horizontal scale is limited but acceptable for MVP and near-term production.

## Recommended Stack Summary

| Layer | Choice | Version (approx.) |
|-------|--------|-------------------|
| Frontend | Next.js + TypeScript | 15.x |
| Backend | Node.js + Fastify + TypeScript | Node 22 LTS, Fastify 5.x |
| Database | PostgreSQL | 16 |
| Android | Kotlin + Jetpack Compose | Kotlin 2.x, Compose BOM current stable |
| Reverse Proxy | Caddy | 2.8+ |
| Auth | JWT + refresh rotation + Argon2id | JWT RFC 7519 |
| Deployment | Docker Compose | v2 |
| Realtime | SSE first, polling fallback | n/a |
| Push Notifications | ntfy.sh (self-hosted) + UnifiedPush | ntfy 2.x |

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

| Code | HTTP | Meaning |
|------|------|---------|
| UNAUTHORIZED | 401 | Missing or invalid access token |
| FORBIDDEN | 403 | Authenticated but insufficient role |
| RESOURCE_NOT_FOUND | 404 | Resource does not exist |
| VALIDATION_ERROR | 422 | Invalid request body/query |
| CONFLICT | 409 | Conflicting state/update |
| RATE_LIMITED | 429 | Too many requests |
| INTERNAL_ERROR | 500 | Unhandled server error |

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
#### POST /calendars/{id}/invites
#### PATCH /calendars/{id}/invites/{inviteId}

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
      "current_server_state": { "id": "uuid", "title": "Other Title", "version": 4, "updated_at": "..." }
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

### Phase 1: MVP Backend
**Goal**: Build a secure and testable REST backend with PostgreSQL, auth, calendars, events, tasks, sync, and conflict detection.
**Duration estimate**: 4-5 weeks (solo developer)
**Deliverables**:
- [ ] Fastify backend scaffold with layered architecture (routes/services/repos)
- [ ] PostgreSQL schema + migrations + seed data (including `version` columns)
- [ ] Auth module (register/login/refresh/logout/me) with Argon2id + rotation
- [ ] Calendar/event/task CRUD with role enforcement and optimistic locking (version check → 409 with conflict payload)
- [ ] Full RRULE support via `rrule` npm library for recurrence expansion and exception handling
- [ ] SSE stream + pull sync endpoint (with version in responses)
- [ ] ntfy.sh notification dispatch service
- [ ] Structured logging (pino), health endpoint (/health), basic rate limiting on auth routes
- [ ] Dockerfiles + docker-compose.dev.yml (includes ntfy container)

**Acceptance Criteria**:
- All auth and CRUD endpoints functional and covered by integration tests.
- Refresh token rotation works; reused token is rejected.
- Role model enforced (member cannot perform owner-only actions).
- Optimistic lock: PATCH with stale version returns 409 with both versions in response.
- Full RRULE parsing (daily/weekly/monthly/yearly, BYDAY, UNTIL, COUNT, EXDATE) verified by unit tests.
- Health endpoint reports app and DB readiness.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Full RRULE edge cases (timezone + DST) delay delivery | High | Use battle-tested `rrule` library; write timezone-specific test cases early |
| Conflict detection complexity in Android offline path | Medium | Design conflict payload contract in Phase 1; implement in Phase 3 |
| Auth implementation mistakes | Medium | Use security checklist, integration tests for all token flows |

### Phase 2: Web Frontend
**Goal**: Deliver full-featured browser UI for calendar and task workflows with real-time updates and visible conflict resolution.
**Duration estimate**: 3-4 weeks (solo developer)
**Deliverables**:
- [ ] Next.js app shell, auth pages, protected routes
- [ ] Calendar month/week/day views with create/edit/delete event flows (RRULE-aware)
- [ ] Task board/list with priority, due filters (today/week/overdue), completion flow
- [ ] Conflict resolution dialog: shown on 409 response; user chooses to keep own version or accept server version
- [ ] Invite/member management UI for shared calendars
- [ ] SSE client integration with automatic reconnect and polling fallback (30s interval)
- [ ] Role-based action visibility (member cannot see delete calendar button)

**Acceptance Criteria**:
- User can complete end-to-end core workflow: login → create calendar → invite → create recurring event → create and complete task.
- Conflict dialog appears when editing an already-modified record; user can choose resolution.
- Realtime updates visible across two browser sessions within 2 seconds.
- All task filters functional.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Calendar UI complexity (recurring event rendering) | High | Use `rrule` library for client-side expansion; ship without drag/drop in V1 |
| Conflict dialog UX confusion | Medium | Keep dialog minimal: show changed fields only; default to server version |
| State inconsistency on live updates | Medium | Centralize cache with TanStack Query; invalidate by entity type on SSE event |

### Phase 3: Android App
**Goal**: Build native Android app with offline-first sync, visible conflict resolution, and Google-free push notifications via ntfy.sh.
**Duration estimate**: 5-6 weeks (solo developer)
**Deliverables**:
- [ ] Kotlin Compose app with login/session management + EncryptedSharedPreferences for token storage
- [ ] Local Room database mirroring events, tasks, calendars (includes `version` column)
- [ ] WorkManager sync jobs (background + foreground) with pull sync on reconnect
- [ ] Conflict handling: on 409 from PATCH, surface conflict dialog identical to web behavior (show changed fields, let user resolve)
- [ ] Offline mutation queue: locally-queued creates/updates replayed on reconnect; tracks local version vs server version
- [ ] Calendar and task screens aligned with web behavior (RRULE expansion via rrule-kotlin or equivalent)
- [ ] UnifiedPush + ntfy.sh integration for push reminders/invites (no Google Play Services required)
- [ ] APK build pipeline with signed debug + release APK for manual sideload

**Acceptance Criteria**:
- App works offline for task/event create and updates; syncs on reconnect without data loss.
- Conflict dialog appears when server version differs from local version at sync time.
- Token refresh and session restoration stable across app restarts and offline periods.
- ntfy push reminders arrive without Google Play Services.
- APK can be installed via adb install or file manager sideload.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Offline conflict detection complexity | High | Implement shared conflict resolution logic; test matrix for create/update/delete combinations |
| ntfy delivery reliability on restricted Android versions | Medium | Fallback: in-app notification center always populated server-side; ntfy is best-effort layer |
| Background WorkManager restrictions (Doze, Battery Saver) | Medium | Use `setRequiredNetworkType(CONNECTED)` + manual pull-to-refresh as user escape hatch |

### Phase 4: Self-Hosting Deployment
**Goal**: Operate TimeLeaf reliably in a local-first self-hosted environment; accessible in home network directly, and from outside via Tailscale.
**Duration estimate**: 1 week (solo developer)
**Deliverables**:
- [ ] Production docker-compose.prod.yml with pinned image tags (backend, web, postgres, caddy, ntfy, uptime-kuma)
- [ ] Caddy config: serves local LAN hostname + Tailscale hostname (both HTTPS via internal TLS)
- [ ] ntfy.sh container with access token auth; users registered on first setup
- [ ] Backup script: nightly pg_dump to local volume, 7 daily + 4 weekly retention, runs as scheduled Docker container
- [ ] Uptime Kuma checks: /health endpoint, ntfy reachability, DB TCP probe
- [ ] .env.prod template with all required secrets (DB password, JWT secret, ntfy token)
- [ ] Runbook: setup, upgrade, rollback, restore procedures documented
- [ ] CI/CD pipeline: GitHub Actions builds and pushes images on main branch merge; deploy script triggers docker compose pull + up on host

**Acceptance Criteria**:
- App accessible on local network at `https://timeleaf.local` without Tailscale.
- App accessible remotely via `https://timeleaf.{tailscale-hostname}`.
- ntfy push notifications delivered to Android app.
- Nightly backup produces valid dump; restore test passes.
- Rolling update via CI/CD pipeline completes without downtime for active users.

**Key Risks**:
| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Caddy TLS for local hostname (no public ACME) | Medium | Use Caddy internal TLS with self-signed cert + trust on client devices |
| CI/CD SSH deploy security | Low | Use dedicated SSH deploy key with restricted permissions; never store in clear text |

## E — Project Structure

```text
timeleaf/
├── packages/
│   ├── shared/                 # shared TS types, zod schemas, API client, error contracts, conflict types
│   └── backend/                # Fastify API server
├── apps/
│   └── web/                    # Next.js frontend
├── android/                    # Kotlin Compose Gradle project (outside pnpm workspace)
│   ├── app/
│   │   └── src/main/
│   │       ├── data/           # Room DB, DAOs, sync repository
│   │       ├── domain/         # use cases, conflict resolution logic
│   │       └── ui/             # Compose screens and ViewModels
│   └── build.gradle.kts
├── infrastructure/
│   ├── docker-compose.yml          # dev environment
│   ├── docker-compose.prod.yml     # production (pinned tags)
│   ├── Caddyfile
│   ├── .env.example
│   ├── scripts/
│   │   ├── backup.sh               # pg_dump + retention logic
│   │   ├── restore.sh
│   │   └── deploy.sh               # docker compose pull + up -d
│   └── postgres/
│       └── init.sql
├── .github/
│   ├── workflows/
│   │   ├── ci.yml                  # test + lint on PR
│   │   └── deploy.yml              # build + push + deploy on main merge
│   ├── concepts/
│   └── Prompts/
├── pnpm-workspace.yaml
└── README.md
```

### Shared Code Boundaries
- packages/shared:
  - API DTOs and validation schemas (zod)
  - Domain enums/constants (roles, status, priorities)
  - HTTP client wrappers + error parser
- Not shared to Android directly:
  - Android uses generated OpenAPI client or manually maintained DTO layer to avoid JS runtime dependency.

## F — Test Strategy

### Unit Tests
- Backend services: role checks, token generation/validation, recurrence expansion helpers, task filter logic.
- Web client logic: view-model transformations, date range calculations, permission-based UI guards.
- Android domain layer: sync merge logic, retry/backoff policy, local queue processing.

### Integration Tests
- Backend API tests against test PostgreSQL (containerized): auth, calendars, events, tasks, notifications, sync changes.
- Refresh token rotation and revocation lifecycle tests.
- SSE connection/auth and event emission contract tests.

### End-to-End Tests
- Web E2E with Playwright:
  - login
  - create calendar
  - invite user
  - create recurring event
  - create task and complete it
- Android E2E/instrumentation:
  - offline create task/event
  - reconnect and sync
  - notification display flow

### Critical Test Cases
- Concurrent event PATCH from two users: second update receives 409 CONFLICT with both versions in response body.
- Web UI: conflict dialog shown on 409; user can select own version or server version; correct version persisted after choice.
- Android offline: event created offline → another user edits same event online → on reconnect, conflict detected and dialog shown.
- Recurring event exception: editing single occurrence creates parent_event_id reference without modifying series.
- Full RRULE: weekly event with BYDAY=MO,WE,FR expands correctly across DST boundary.
- Offline Android sync: create task offline → sync on reconnect → task appears on web with correct version.
- Role enforcement: member cannot delete calendar (only owner).
- Token refresh rotation: old refresh token invalidated after use; replay of old token returns 401.
- Soft delete: deleted events hidden in calendar views but present in DB with deleted_at set.
- ntfy notification: backend dispatches ntfy push; mock ntfy server records message; Android test client receives it.

### Quality Gates (production-ready)
- Backend: >=80% statement coverage on service layer, all critical auth/sync tests mandatory.
- Web: all critical E2E scenarios green on CI.
- Android: sync/conflict instrumentation suite green before release.
- No critical/high security issues from dependency scanner.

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
