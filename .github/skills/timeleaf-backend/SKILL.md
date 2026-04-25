---
name: timeleaf-backend
description: "Implement the TimeLeaf Fastify backend (Phase 1). Use when scaffolding backend structure, implementing auth, calendar, event, task, sync, or notification routes, writing DB migrations, or setting up the Fastify app. Triggers: fastify setup, auth module, JWT, refresh token, calendar routes, event routes, task routes, RRULE, optimistic locking, SSE sync, database migration, backend scaffold, repositories, services, ntfy dispatch."
argument-hint: "Which backend feature or module to implement."
---

# TimeLeaf Backend — Phase 1

## Project Reference
Full spec in [.github/concepts/timeleaf-concept.md](../../concepts/timeleaf-concept.md) — sections A (stack), B (schema), C (API), D Phase 1.

## Stack
- **Runtime**: Node.js 22 LTS
- **Framework**: Fastify 5.x + TypeScript
- **Validation**: `@fastify/zod` + shared zod schemas from `packages/shared`
- **Database**: PostgreSQL 16 via `postgres` (npm)
- **Auth**: JWT (RS256, 15-min access) + opaque refresh tokens (30 days, httpOnly cookie)
- **Password hashing**: Argon2id (`argon2` npm package)
- **Logging**: pino (built into Fastify)
- **Recurrence**: `rrule` npm package
- **Rate limiting**: `@fastify/rate-limit`

## Folder Structure

```
packages/backend/
├── src/
│   ├── app.ts             # Fastify instance, plugin registration
│   ├── server.ts          # listen() entry point
│   ├── config.ts          # env parsing with zod (DATABASE_URL, JWT_*, NTFY_*)
│   ├── db/
│   │   ├── index.ts       # postgres client singleton
│   │   └── migrations/    # numbered .sql files (001_init.sql, etc.)
│   ├── auth/
│   │   ├── auth.routes.ts
│   │   ├── auth.service.ts
│   │   └── auth.repo.ts
│   ├── calendars/
│   ├── events/
│   ├── tasks/
│   ├── notifications/
│   ├── sync/
│   │   ├── sse.ts         # SSE broadcaster
│   │   └── sync.routes.ts
│   ├── middleware/
│   │   ├── authenticate.ts  # verifies access JWT, attaches req.user
│   │   └── authorize.ts     # RBAC: checks calendar membership and role
│   └── plugins/
│       ├── cors.ts
│       ├── rate-limit.ts
│       └── health.ts
├── tests/
│   ├── helpers/
│   │   ├── db.ts          # test DB setup / teardown
│   │   └── fixtures.ts    # seed data helpers
│   └── integration/       # one file per module
└── package.json
```

## Layer Conventions
- **Route** (`*.routes.ts`): Fastify plugin. Input validation only. Calls service. Never touches DB directly.
- **Service** (`*.service.ts`): Business logic. Orchestrates repos. Throws typed errors.
- **Repo** (`*.repo.ts`): SQL queries only. Returns raw typed rows. Never throws business errors.

## Auth Module — Critical Details

### Token Strategy
```typescript
// Access token — RS256, 15 min, contains userId + email
// Refresh token — crypto.randomBytes(32).toString('hex'), hashed with SHA-256 before DB write
// Refresh token stored in httpOnly, Secure, SameSite=Strict cookie
```

### Refresh Token Rotation
1. Client sends refresh token in cookie.
2. Service looks up hash in `refresh_tokens` table.
3. If found and not revoked and not expired → issue new access + refresh token.
4. Mark old refresh token as `revoked_at = NOW()`, set `replaced_by_token_id`.
5. If token is already revoked → **revoke entire token family** (all tokens sharing ancestor).

### Rate Limiting (auth routes only)
```typescript
// POST /auth/login: 5 req / 15 min per IP
// POST /auth/refresh: 10 req / 15 min per IP
// POST /auth/register: 5 req / 15 min per IP
```

## Optimistic Locking Pattern
Every `PATCH /events/:id` and `PATCH /tasks/:id` must:
1. Parse `version` from request body (required, integer).
2. Run SQL: `UPDATE events SET ..., version = version + 1 WHERE id = $1 AND version = $2 RETURNING *`
3. If 0 rows updated → fetch current row → return 409 with `{ your_changes, current_server_state }`.
4. If 1 row updated → return 200 with updated entity.

## RRULE Integration
```typescript
import { RRule, RRuleSet } from 'rrule';
// Expand occurrences for a date range query:
const rule = RRule.fromString(event.recurrence_rule);
const occurrences = rule.between(rangeStart, rangeEnd);
// Exception handling: EXDATE entries stored in events.recurrence_rule as EXDATE:...
// Single occurrence edit: creates a new event row with parent_event_id = original.id
```

## SSE Broadcaster
```typescript
// src/sync/sse.ts
// In-memory subscriber map: Map<userId, Set<Reply>>
// On event/task/calendar mutation: broadcastToUser(userId, { type, payload })
// SSE auth: Bearer token in Authorization header OR ?token= query param
// Client reconnect: Last-Event-ID header support for missed events
```

## Migration Convention
```
migrations/
├── 001_init.sql          # Full schema from concept section B
├── 002_add_push_tokens.sql
```
Each migration file has `-- up:` and `-- down:` sections. A simple migration runner reads and splits on those markers.

## Phase 1 Acceptance Checklist
- [ ] All auth endpoints pass integration tests (register, login, refresh rotation, replay rejection, logout)
- [ ] Rate limiting active on auth routes
- [ ] CRUD for calendars, events, tasks with role enforcement
- [ ] Optimistic locking: stale `version` returns 409 with full conflict payload
- [ ] RRULE expansion tested: daily, weekly (BYDAY), monthly, UNTIL, COUNT, EXDATE, DST boundary
- [ ] SSE stream emits on mutations; pull sync returns correct changes since timestamp
- [ ] ntfy dispatch service sends to configured topic URL
- [ ] GET /health returns `{ app: "ok", db: "ok" }`
- [ ] pino structured logs include correlation_id on every request
- [ ] No hardcoded secrets; all config via env with zod validation

## Security Checklist (OWASP)
- [ ] Passwords: Argon2id, memoryCost >= 65536, timeCost >= 3
- [ ] JWT: RS256 algorithm enforced on verify
- [ ] Refresh token: stored as SHA-256 hash only — never plaintext
- [ ] SQL: all queries parameterized — no string concatenation
- [ ] CORS: explicit allowlist matching Caddy hostnames
- [ ] Input: zod validation on every request body and query string
- [ ] Error responses: no stack traces in production

## Invoke These Skills When Needed
- Writing tests → `javascript-typescript-jest`
- Reviewing SQL schema → `postgresql-code-review`
- Optimizing a query → `postgresql-optimization`
- Security audit of a route → `security-review`
