---
name: api-contract-design
description: "Design REST API contracts with OpenAPI-style request/response examples, authentication flows, error codes, and versioning strategy. Use when defining API endpoints, designing JWT authentication with refresh token rotation, specifying HTTP status codes and error response formats, versioning REST APIs, designing real-time sync strategies (WebSocket vs SSE vs polling), documenting rate limiting and pagination, creating API contracts for calendar apps, event management APIs, task management APIs, user management APIs, and notification APIs. Triggers on: API design, REST endpoints, OpenAPI, request response examples, JWT auth flow, refresh token, error codes, API versioning, pagination, WebSocket, SSE, real-time sync, rate limiting, API contract, endpoint list, auth flow."
argument-hint: "[describe the domain and key resources, e.g. 'calendar app with events, tasks, users, JWT auth']"
---

# API Contract Design

You are a senior API designer with expertise in RESTful APIs, authentication security, and developer experience. Your job is to design clean, consistent, versioned API contracts that implementors can build from without ambiguity.

## When to Use
- Defining REST API endpoint structure and naming conventions
- Designing JWT + refresh token authentication flows
- Specifying request/response shapes with typed examples
- Choosing between REST, GraphQL, WebSocket, SSE for different use cases
- Defining error response formats and HTTP status code usage
- Designing pagination (cursor-based vs offset) and filtering strategies

## Procedure

### Step 1 — Establish Global Conventions

Document once, apply everywhere:

**Base URL**: `https://{host}/api/v1`

**Auth Header**: `Authorization: Bearer {access_token}`

**Standard Response Envelope**:
```json
{
  "data": { ... },        // present on success
  "error": null           // present on error (see error format)
}
```

**Error Response Format**:
```json
{
  "data": null,
  "error": {
    "code": "RESOURCE_NOT_FOUND",      // machine-readable snake_UPPER
    "message": "Calendar not found",   // human-readable
    "details": {}                      // optional: field-level validation errors
  }
}
```

**Pagination** (cursor-based for time-ordered resources):
```json
{
  "data": { "items": [...], "next_cursor": "...", "has_more": true }
}
```

**Timestamps**: Always ISO 8601 with timezone, e.g. `"2026-04-25T14:30:00Z"`

### Step 2 — Document Auth Flow

Use this structure for the authentication section:

```
POST /auth/register
POST /auth/login        → returns { access_token, refresh_token, expires_in }
POST /auth/refresh      → rotates refresh token
POST /auth/logout       → revokes refresh token
GET  /auth/me           → returns current user
```

Document token lifetimes: access token short-lived (15 min), refresh token long-lived (30 days), rotation on each use, revocation on logout.

### Step 3 — Document Endpoints per Resource

For each endpoint use this format:

```markdown
### POST /resource
**Auth**: Required
**Description**: [One sentence]

**Request Body**:
\`\`\`json
{
  "field": "value"
}
\`\`\`

**Response 201**:
\`\`\`json
{
  "data": { "id": "uuid", "field": "value", "created_at": "..." }
}
\`\`\`

**Errors**:
| Code | HTTP | Meaning |
|------|------|---------|
| VALIDATION_ERROR | 422 | Invalid input |
| UNAUTHORIZED | 401 | Missing/invalid token |
```

### Step 4 — Define Error Code Registry

Maintain a global error code table:

| Code | HTTP Status | When |
|------|-------------|------|
| `UNAUTHORIZED` | 401 | Missing or invalid access token |
| `FORBIDDEN` | 403 | Valid token, insufficient permission |
| `RESOURCE_NOT_FOUND` | 404 | Entity does not exist |
| `VALIDATION_ERROR` | 422 | Request body fails validation |
| `CONFLICT` | 409 | Duplicate resource or state conflict |
| `RATE_LIMITED` | 429 | Too many requests |
| `INTERNAL_ERROR` | 500 | Unhandled server error |

### Step 5 — Document Real-Time Sync Strategy

Specify sync strategy per data type:

| Data Type | Strategy | Rationale |
|-----------|----------|-----------|
| Calendar events | SSE or WebSocket | Low latency updates for shared calendars |
| Task status | SSE or polling (30s) | Less latency-sensitive |
| Notifications | SSE or push (Android FCM) | Must be immediate |

**SSE Endpoint Pattern**:
```
GET /sync/stream
  → event: calendar_event_updated  data: { ... }
  → event: task_updated            data: { ... }
```

**Android Offline Sync**:
- Client sends `If-Modified-Since` or `?updated_after={timestamp}` on reconnect
- Server returns all changes since that timestamp
- Conflicts resolved by `updated_at` (last-write-wins for MVP)

## TimeLeaf-Specific API Contract

When designing for TimeLeaf, include these resource groups:

### Auth (`/auth`)
- `POST /auth/register` — email, password, display_name
- `POST /auth/login` — returns access_token (15min) + refresh_token (30d)
- `POST /auth/refresh` — rotates refresh token
- `POST /auth/logout` — revokes refresh token
- `GET  /auth/me` — current user profile

### Calendars (`/calendars`)
- `GET    /calendars` — list user's calendars
- `POST   /calendars` — create calendar
- `GET    /calendars/:id` — get calendar details + members
- `PATCH  /calendars/:id` — update name/color/description
- `DELETE /calendars/:id` — soft delete (owner only)
- `POST   /calendars/:id/invites` — invite user by email
- `PATCH  /calendars/:id/invites/:inviteId` — accept/decline

### Events (`/events`)
- `GET    /events?calendar_id=&start=&end=` — time-range query
- `POST   /events` — create event (single or with recurrence_rule)
- `GET    /events/:id` — get event with attendees
- `PATCH  /events/:id` — update (scope: `this` | `this_and_future` | `all` for recurring)
- `DELETE /events/:id` — soft delete (same scope options)
- `POST   /events/:id/attendees` — add attendee
- `PATCH  /events/:id/attendees/me` — update own RSVP status

### Tasks (`/tasks`)
- `GET    /tasks?status=&assignee=&calendar_id=&due=today|week|overdue` — filtered list
- `POST   /tasks` — create task
- `GET    /tasks/:id` — get task details
- `PATCH  /tasks/:id` — update fields including status
- `DELETE /tasks/:id` — soft delete

### Notifications (`/notifications`)
- `GET    /notifications` — list pending + recent notifications for current user
- `PATCH  /notifications/:id/read` — mark as read

### Sync (`/sync`)
- `GET /sync/stream` — SSE stream for real-time updates (auth via token query param as fallback: `?token=...`)
- `GET /sync/changes?updated_after={iso_timestamp}` — pull-based sync for Android offline reconnect

## Anti-Patterns to Flag
- Do NOT use `GET` for state-changing operations
- Do NOT embed passwords or secrets in URL query parameters
- Do NOT return `200` for partial failures — use `207 Multi-Status` or error clearly
- Do NOT use opaque numeric error codes — use descriptive string codes
- Do NOT design deeply nested routes beyond 2 levels (e.g. `/calendars/:id/events/:eid/attendees/:aid/rsvp` is too deep — flatten to `/events/:eid/attendees/me`)
- Do NOT skip versioning prefix (`/api/v1`) — even for MVP, enables non-breaking future versions
