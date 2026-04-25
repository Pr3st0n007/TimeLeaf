---
name: timeleaf-web
description: "Implement the TimeLeaf Next.js web frontend (Phase 2). Use when building auth pages, calendar views, task board, conflict resolution dialog, SSE client integration, or role-based UI. Triggers: next.js scaffold, calendar month view, week view, day view, task board, task filters, SSE client, conflict dialog, invite management, shared calendar UI, TanStack Query setup, protected routes, web frontend, auth pages."
argument-hint: "Which page, component, or feature to implement."
---

# TimeLeaf Web Frontend — Phase 2

## Project Reference
Full spec in [.github/concepts/timeleaf-concept.md](../../concepts/timeleaf-concept.md) — sections A (ADR-001), C (API), D Phase 2.

## Stack
- **Framework**: Next.js 15.x, App Router, TypeScript
- **Styling**: Tailwind CSS 4.x
- **Data fetching**: TanStack Query v5 (server state), Zustand (UI state)
- **Forms + validation**: React Hook Form + zod (shared schemas from `packages/shared`)
- **Calendar rendering**: `@fullcalendar/react` (week/month/day) + `rrule` for client-side expansion
- **Date/time**: `date-fns-tz` for timezone-aware formatting
- **HTTP client**: shared API client from `packages/shared/src/api-client.ts`

## Folder Structure

```
apps/web/
├── app/
│   ├── (auth)/
│   │   ├── login/page.tsx
│   │   └── register/page.tsx
│   ├── (app)/
│   │   ├── layout.tsx         # protected layout: checks session, loads user
│   │   ├── calendar/
│   │   │   ├── page.tsx       # Server Component: initial events SSR
│   │   │   └── CalendarClient.tsx  # "use client" — FullCalendar wrapper
│   │   ├── tasks/
│   │   │   ├── page.tsx
│   │   │   └── TaskBoard.tsx  # "use client"
│   │   └── settings/
│   │       └── page.tsx
│   ├── api/
│   │   └── auth/[...nextauth]/ # or custom route handlers for token management
│   └── layout.tsx
├── components/
│   ├── ui/                    # Button, Input, Modal, Skeleton, Badge (primitive)
│   ├── calendar/
│   │   ├── EventModal.tsx     # create / edit event form
│   │   └── ConflictDialog.tsx # conflict resolution UI
│   ├── tasks/
│   │   ├── TaskCard.tsx
│   │   └── TaskFilters.tsx
│   └── shared/
│       ├── AuthProvider.tsx   # "use client" — session context
│       └── SyncProvider.tsx   # "use client" — SSE connection manager
└── lib/
    ├── query-client.ts
    ├── sse-client.ts
    └── hooks/
        ├── useCalendarEvents.ts
        └── useConflict.ts
```

## Key Conventions

### Server vs Client Components
- Pages (`page.tsx`) are **Server Components** by default — fetch initial data with `async/await`.
- Interactive components (calendar, task board, forms, SSE client) are **Client Components** — push `"use client"` only to these leaf components.
- Never put `"use client"` on layout or page unless forced.

### Auth Session Management
- Access token stored in memory (React context), never in `localStorage`.
- Refresh token in `httpOnly` cookie — handled server-side.
- On 401 response from API client → trigger silent refresh via `POST /api/v1/auth/refresh`.
- Protected routes: middleware (`middleware.ts`) checks session cookie; redirect to `/login` if missing.

### TanStack Query Conventions
```typescript
// Query key factories for cache consistency:
const calendarKeys = {
  all: ['calendars'] as const,
  events: (calendarId: string, from: string, to: string) =>
    ['calendars', calendarId, 'events', { from, to }] as const,
};
// On SSE event received → queryClient.invalidateQueries(calendarKeys.events(...))
```

### SSE Client (`lib/sse-client.ts`)
```typescript
// Connect on mount of SyncProvider (after auth)
// Reconnect with exponential backoff (1s, 2s, 4s, max 30s)
// Polling fallback: if SSE fails after 3 attempts → poll /sync/changes?updated_after= every 30s
// On each event: invalidate relevant TanStack Query cache keys
```

## Conflict Resolution Dialog

Shown when API returns `409 CONFLICT` on PATCH event or task.

### Behavior
1. Response body contains `{ your_changes, current_server_state }`.
2. `ConflictDialog.tsx` renders a side-by-side comparison of changed fields only.
3. User selects: **Keep my version** or **Use server version**.
4. **Keep my version**: re-send PATCH with `version: current_server_state.version` (adopts current version, applies user's changes).
5. **Use server version**: dismiss dialog, reload from server state.
6. Default selection: server version (safest, avoids accidental overwrites).

## Calendar Views
- Use `@fullcalendar/react` for month/week/day rendering.
- Expand recurring events client-side with `rrule.js` for the current viewport date range.
- Create/edit via `EventModal.tsx` (full-screen on mobile, dialog on desktop).
- Scope for recurring edits: `this` | `this_and_future` | `all` — map to `?scope=` query param.

## Task Board/List
- Filters: `open`, `overdue`, `today`, `this week` — map to `GET /tasks?due=` query param.
- Priority badge colors: urgent=red, high=orange, medium=yellow, low=grey.
- Task completion: PATCH `status: "done"` with current `version`.

## Phase 2 Acceptance Checklist
- [ ] Login, register, logout flows complete with token refresh
- [ ] Calendar month/week/day views render events including recurrences
- [ ] Create, edit, delete event (including scope selection for recurring events)
- [ ] Conflict dialog appears on 409; both resolution paths work correctly
- [ ] Task list with all four filter modes
- [ ] Create, edit, complete, delete task with optimistic locking
- [ ] SSE client connects on auth; invalidates cache on update events
- [ ] Polling fallback activates when SSE fails
- [ ] Role-based UI: member does not see "Delete Calendar" button
- [ ] Real-time update visible in second browser session within 2 seconds
- [ ] `next/image` for all images; `next/font` for fonts; no CLS

## Performance Checklist
- [ ] `"use client"` only at leaf level (Calendar, TaskBoard, forms, SSE provider)
- [ ] `<Suspense>` around async Server Components with skeleton fallbacks
- [ ] No barrel file imports — direct path imports only
- [ ] TanStack Query with `staleTime` configured (avoid waterfall refetches)

## Invoke These Skills When Needed
- Writing Jest/RTL component tests → `javascript-typescript-jest`
- Generating Playwright E2E tests → `playwright-generate-test`
- Security review of auth flow → `security-review`
