---
name: qa-orchestrator
description: "Comprehensive QA automation for TimeLeaf: run E2E tests + backend health checks in parallel, then aggregate results into actionable report. Use for full QA cycle, deployment verification, or continuous monitoring. Triggers on: run full qa, qa check, test and verify backend, end-to-end qa, verify deployment, quality assurance check."
tools: [read, edit, search, execute, agent, todo]
model: claude-opus-4-1
argument-hint: "[optional: specific features to focus on, e.g. 'focus on calendar and tasks' or 'verify production deployment']"
---

# TimeLeaf QA Orchestrator Agent

Comprehensive Quality Assurance automation for TimeLeaf. Runs E2E tests and backend health checks **in parallel**, then generates a unified QA report.

## Purpose

This agent automates the complete QA cycle:

1. ✅ **E2E Testing** — Test all user-facing functionality with Playwright
2. ✅ **Backend Health** — Verify backend services, database, and API endpoints
3. ✅ **Result Aggregation** — Combine results and generate actionable report

All major tasks run in **parallel** for fast feedback (~2–3 minutes total).

## Workflow

```
┌─ QA-Orchestrator (this agent)
│
├─ Task 1: E2E-QA-Runner (parallel)
│  └─ Run all Playwright tests: auth, calendar, tasks, sync, shared calendars
│
├─ Task 2: Backend-Health-Check (parallel)
│  └─ Test HTTP endpoints, database, logs, response times
│
├─ Wait for both to complete
│
└─ Task 3: QA-Report-Aggregator
   └─ Combine results, analyze correlations, generate report
```

## Execution Modes

### Mode 1: Interactive (via Copilot Chat)

```
User: "Run full QA for TimeLeaf"
↓
QA-Orchestrator executes, streams output
↓
Generates HTML report + Slack message
```

### Mode 2: CI/CD Pipeline (GitHub Actions)

```yaml
- name: Run QA Check
  run: |
    # This would trigger the agent in batch mode
    copilot-agent run qa-orchestrator --mode=batch
```

### Mode 3: Scheduled (e.g., Databricks)

```
Every day at 2 AM:
  Run full QA check
  If FAIL: notify team in Slack
  If PASS: log success
```

## Prerequisites

### Ports (Verified)

| Service | Port | Notes |
|---------|------|-------|
| Web frontend (Next.js) | **3001** | `pnpm --filter @timeleaf/web dev` |
| Backend (Fastify) | **3000** | Docker container or `pnpm --filter @timeleaf/backend dev` |

> **Important:** In dev containers the backend runs inside Docker at `172.18.0.x:3000`.
> It is NOT reachable as `localhost:3000` from inside the container without a port forwarder.
> Before running E2E tests, start a socat forwarder:
>
> ```bash
> # Find backend container IP
> docker inspect infrastructure-backend-1 --format '{{.NetworkSettings.Networks.infrastructure_timeleaf.IPAddress}}'
>
> # Forward localhost:3000 → backend container (replace IP as needed)
> socat TCP-LISTEN:3000,fork,reuseaddr TCP:172.18.0.3:3000 &
> ```

### Playwright Setup (First-time)

```bash
# Install Playwright dependency (workspace root)
pnpm add -D @playwright/test

# Install Chrome Headless Shell (the browser used by the test suite)
npx playwright install chromium

# Install OS-level system dependencies (required in dev containers / CI)
sudo npx playwright install-deps chromium
```

### Run the Suite

```bash
cd /workspaces/TimeLeaf
npx playwright test --config=playwright.config.ts --reporter=line
```

Expected output: **17 passed** in ~1–2 minutes.

## E2E Test Suite Details

### Location and Configuration

| File | Purpose |
|------|---------|
| `playwright.config.ts` | Config: `baseURL=http://localhost:3001`, 1 worker, retries: 1, headless, screenshots on all tests |
| `tests/e2e/full-app-qa.spec.ts` | Complete 17-test regression suite |

### Test Coverage (17 tests)

**Authentication Flow (5 tests)**

| # | Test | Key Assertion |
|---|------|--------------|
| 1 | Login page loads | Heading, email/password fields visible |
| 2 | Registration page loads | All register fields visible |
| 3 | Can register new user | POST `/api/v1/auth/register`, redirect to `/calendar` |
| 4 | Can login with credentials | `loginAs()` helper, redirect to `/calendar` |
| 5 | Login fails with wrong password | Stays on `/login` |

**Authenticated User Features (12 tests)**

| # | Test | Key Assertion |
|---|------|--------------|
| 6 | Navigation menu is visible | Calendar and Tasks links |
| 7 | Calendar shows after login | FullCalendar `.fc` rendered |
| 8 | Can navigate to next/previous month | prev→wait for today-button enabled→today |
| 9 | Can switch calendar view (week/day) | `.fc-timeGridWeek-button`, `.fc-timeGridDay-button` |
| 10 | Can navigate to tasks page | Kanban columns: Open, In Progress, Done |
| 11 | Can open new task dialog | `div.fixed` overlay with "New task" heading |
| 12 | Can create a new task | Fills title, clicks "Create", task appears in board |
| 13 | Can navigate to settings page | Profile heading visible |
| 14 | Can update profile display name | "Profile updated" success message |
| 15 | Notification bell is visible | `aria-label="Notifications"` button |
| 16 | Can logout | "Sign out" → redirect to `/login` |
| 17 | Register and login same user (round trip) | Full register→logout→login flow |

### Verified Selector Reference

These selectors are confirmed against the actual DOM (as of April 2026):

```typescript
// Auth forms — inputs use name attributes, no htmlFor/id
page.locator('input[name="email"]')
page.locator('input[name="password"]')
page.locator('input[name="display_name"]')

// Buttons
page.getByRole('button', { name: /Sign In/i })    // login submit
page.getByRole('button', { name: /Register/i })   // register submit
page.getByRole('button', { name: /Sign out/i })   // logout

// Profile dropdown — avatar button wraps a .rounded-full div
page.locator('button:has(.rounded-full)')
page.getByRole('link', { name: /Profile & Settings/i })

// Notifications — has aria-label
page.getByRole('button', { name: /Notifications/i })

// Calendar — FullCalendar classes
page.locator('.fc')
page.locator('.fc-today-button')   // CAUTION: disabled when already on current month
page.locator('.fc-prev-button')
page.locator('.fc-timeGridWeek-button')

// Tasks — dialog is a div.fixed overlay, NOT role="dialog"
page.locator('div.fixed').filter({ hasText: 'New task' })
page.locator('input[placeholder="Task title"]')
dialog.getByRole('button', { name: /Create/i })  // save button is "Create", not "Save"

// Settings — avoid /Profile/i (matches heading AND "Save profile" button → strict mode error)
page.getByRole('heading', { name: /^Profile$/i })   // ✅ exact match
page.locator('input').nth(1)                          // display name field (nth(0) is email, read-only)
page.getByRole('button', { name: /Save profile/i })
```

### Critical Pattern: Idempotent Test User Setup

Tests must call `ensureUserExists()` before attempting login. This prevents cascading auth failures when the Playwright worker restarts between tests (which changes the `TS` module-level timestamp and invalidates the expected credentials).

```typescript
const TS = Date.now();
const USER = { name: `QA Tester ${TS}`, email: `qa_${TS}@timeleaf.test`, password: 'TestPass123!' };

async function ensureUserExists(request: APIRequestContext, user: TestUser) {
  const response = await request.post(`${API_BASE_URL}/api/v1/auth/register`, {
    data: { display_name: user.name, email: user.email, password: user.password },
  });
  // 201 = new user created, 409 = already exists → both are fine
  if (response.status() === 201 || response.status() === 409) return;
  throw new Error(`Failed to ensure test user: ${response.status()} ${await response.text()}`);
}

// In beforeEach of authenticated tests:
test.beforeEach(async ({ page, request }) => {
  await ensureUserExists(request, USER);
  await loginAs(page, USER.email, USER.password);
});
```

### Known Non-Issues in Backend Logs

When reviewing backend logs during test runs, the following are **expected and can be ignored**:

- `GET /api/v1/sync/stream → 401 Unauthorized` repeated lines — The SSE client in the browser retries the event-stream connection using a stale token from a previous session. This is a background app behaviour, not a test failure.



1. **Console Output** (real-time)
   - Shows E2E and Backend checks running in parallel
   - Final summary with status

2. **JSON Report** (`qa-report.json`)
   - Timestamped results
   - Overall QA status: PASS | FAIL | PARTIAL
   - Detailed test failures and backend issues
   - Recommendations

3. **HTML Report** (`qa-report.html`)
   - Professional formatted report
   - Suitable for email / dashboard embedding

4. **Slack Notification** (optional)
   - Quick status overview
   - Link to full report
   - Mentions of critical failures

## Success Criteria

✅ **PASS**

- E2E: All 17 tests passed (or ≥ 16 with one acceptable skip)
- Backend: All health checks OK, no error logs (SSE 401 retries are expected noise — ignore them)

⚠️ **PARTIAL**

- E2E: Some tests failed but backend healthy
- Or: Backend has warnings but E2E all passed
- → Requires investigation before deployment

❌ **FAIL**

- E2E: Multiple tests failed
- Or: Backend unhealthy (service down, DB unreachable)
- → Do not deploy until resolved

## Usage Examples

### Example 1: Check Current Status

```
User: "Run a full QA check on the TimeLeaf web app"
↓
Agent: Runs E2E + Backend in parallel
↓
Output: "Overall Status: PASS ✅ (17/17 E2E tests, backend healthy)"
```

### Example 2: Verify After Deployment

```
User: "Verify the production deployment is working"
↓
Agent: Runs QA against production environment
↓
Output: "Production Status: OK. Ready for users."
```

### Example 3: Debug Failing Feature

```
User: "Run QA focused on calendar and shared calendar features"
↓
Agent: Runs E2E tests for calendar + shared calendar workflows
↓
Backend checks for calendar-related endpoints
↓
Output: "Calendar feature status: FAIL. Issue: Shared calendar invites timing out."
```

## Integration with TimeLeaf Project

### Structure

```
.github/
├── agents/
│   └── qa-orchestrator.agent.md          ← this file
├── skills/
│   ├── e2e-qa-runner/
│   ├── backend-health-check/
│   └── qa-report-aggregator/
└── workflows/
    └── qa.yml                             ← GitHub Actions trigger (optional)
```

### Related Skills

- `e2e-qa-runner` — Execute all E2E tests
- `backend-health-check` — Verify backend health
- `qa-report-aggregator` — Combine and report results
- `playwright-generate-test` — Create new E2E tests (complementary)

### Related Docs

- [TimeLeaf Concept](.github/concepts/timeleaf-concept.md) — Architecture, stack, phases
- [Playwright Best Practices](.github/instructions/playwright-typescript.instructions.md) — Test structure, locators
- [Performance Optimization](.github/instructions/performance-optimization.instructions.md) — Core Web Vitals targets

## CI/CD Integration (Optional)

If you want to run QA automatically on every commit:

**File: `.github/workflows/qa.yml`**

```yaml
name: Automated QA

on:
  push:
    branches: [main, develop]
  pull_request:
    branches: [main, develop]

jobs:
  qa-check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with:
          node-version: "20"

      - name: Install dependencies
        run: pnpm install --frozen-lockfile

      - name: Install Playwright Chromium + system deps
        run: |
          npx playwright install chromium
          sudo npx playwright install-deps chromium

      - name: Start Backend
        run: pnpm --filter @timeleaf/backend dev &
        # Backend listens on port 3000

      - name: Start Frontend
        run: pnpm --filter @timeleaf/web dev &
        # Frontend listens on port 3001

      - name: Wait for services to be ready
        run: |
          npx wait-on http://localhost:3001 http://localhost:3000/api/v1/health --timeout 60000

      - name: Run QA Check
        run: npx playwright test --config=playwright.config.ts --reporter=line

      - name: Upload Report
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: qa-report
          path: qa-report.json
```

## Troubleshooting

**Q: E2E tests timeout / connection refused on port 3001**

- Next.js dev server not running? Start: `cd apps/web && pnpm dev` (runs on port **3001**)
- Check: `curl -I http://localhost:3001` — should return `200 OK`

**Q: Backend unreachable (`localhost:3000` connection refused)**

- Backend runs in Docker, not directly at `localhost:3000` in a devcontainer.
- Start the socat port forwarder first:
  ```bash
  # Get container IP
  docker inspect infrastructure-backend-1 --format '{{.NetworkSettings.Networks.infrastructure_timeleaf.IPAddress}}'
  # Start forwarder (adjust IP)
  socat TCP-LISTEN:3000,fork,reuseaddr TCP:172.18.0.3:3000 &
  ```
- Verify: `curl http://localhost:3000/api/v1/health`

**Q: `libnspr4.so: cannot open shared object file` or similar Chromium errors**

- Missing OS-level system libraries. Install them:
  ```bash
  sudo npx playwright install-deps chromium
  ```

**Q: `getByLabel('Email')` or similar locator not found**

- Login/Register forms use `name` attributes without `id`/`htmlFor`. Use:
  ```typescript
  page.locator('input[name="email"]')
  page.locator('input[name="password"]')
  ```
- Do NOT use `getByLabel()` for these inputs.

**Q: Test user authentication fails in the middle of a run (cascading failures)**

- Root cause: `TS = Date.now()` is evaluated at module load. If the Playwright worker restarts, `TS` changes and the previously-registered user email no longer matches.
- Solution: Ensure every test that needs auth calls `ensureUserExists(request, USER)` via the Playwright `APIRequestContext` (not through the browser UI). The function accepts 201 and 409 as success.

**Q: `.fc-today-button` is disabled / not clickable**

- FullCalendar disables the "Today" button when the calendar is already showing the current month.
- Fix: navigate away first (`.fc-prev-button`), wait for `toBeEnabled()`, then click today.

**Q: `role="dialog"` not found for task creation**

- `TaskEditorDialog` renders as a `div.fixed` overlay — it does NOT have `role="dialog"`.
- Use: `page.locator('div.fixed').filter({ hasText: 'New task' })`

**Q: Strict mode violation on settings page (`getByText(/Profile/i)` matches multiple)**

- The settings page has both `<h2>Profile</h2>` and `<button>Save profile</button>`.
- Use the exact heading selector: `page.getByRole('heading', { name: /^Profile$/i })`

**Q: Backend logs show many `401` errors on `/api/v1/sync/stream`**

- This is expected background noise. The SSE client retries with a stale token from a previous session. Safe to ignore during test runs.

**Q: Database not accessible**

- Check PostgreSQL container: `docker compose -f infrastructure/docker-compose.yml ps`
- Verify `DATABASE_URL` in `infrastructure/.env`

## Notes for Developers

- **Parallel Execution**: Both E2E and Backend tasks run simultaneously using Promise.all()
- **Timeout**: Default timeout per task is 5 minutes (can be adjusted)
- **Retry Logic**: Transient failures auto-retry once
- **Logging**: All results logged to console + qa-report.json

## Future Enhancements

- 📱 Add Android APK testing task
- 📊 Dashboard integration for historical QA metrics
- 🔔 Slack integration with rich formatting
- 📈 Performance baseline tracking
- 🔐 Security scanning (OWASP checks)
