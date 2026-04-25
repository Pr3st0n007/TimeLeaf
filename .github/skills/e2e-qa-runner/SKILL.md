---
name: e2e-qa-runner
description: "Execute all Playwright E2E tests for TimeLeaf web app and collect results. Tests all user workflows (auth, calendar, tasks, shared calendars). Triggers on: run e2e tests, qa test suite, test website, playwright test run, full e2e test."
---

# E2E QA Test Runner

Execute comprehensive end-to-end tests for the TimeLeaf web application using Playwright.

## Scope

This skill runs **all Playwright E2E tests** in the tests/e2e directory and collects:

- ✅ Passed tests (count)
- ❌ Failed tests (names + error details)
- ⏱️ Execution time
- 📊 Coverage metrics (features tested)

## Features Tested

- **Authentication**: Login, register, logout, session management
- **Calendar**: Month/week/day views, create events, edit events, delete events
- **Tasks**: Create task, mark done, filter by status, assign to user
- **Shared Calendars**: Invite user, accept invite, revoke access
- **Sync**: Real-time updates via SSE, conflict resolution
- **Role-Based Access**: Admin vs member permissions

## Execution Steps

1. Start backend server (if not running): `pnpm --filter backend dev`
2. Start frontend dev server (if not running): `pnpm --filter web dev`
3. Run all tests: `pnpm --filter backend run test:e2e`
4. Collect results into structured format:
   ```json
   {
     "timestamp": "2026-04-25T14:30:00Z",
     "status": "passed|failed",
     "summary": {
       "total": 42,
       "passed": 40,
       "failed": 2
     },
     "failures": [
       {
         "name": "Event Creation > should create event with attendees",
         "error": "Timeout waiting for element",
         "file": "tests/e2e/events.spec.ts"
       }
     ],
     "duration_seconds": 145
   }
   ```

## Output Format

Return structured JSON with:

- `status`: "passed" | "failed"
- `summary`: { total, passed, failed, skipped }
- `failures`: Array of { name, error, file }
- `duration_seconds`: Total runtime
- `features_tested`: List of tested features with pass/fail

## Integration

This skill is typically called by the **QA-Orchestrator Agent** as one of two parallel tasks.

**Related skills:**

- `backend-health-check` — runs in parallel for full QA cycle
- `qa-report-aggregator` — aggregates this output with backend results
