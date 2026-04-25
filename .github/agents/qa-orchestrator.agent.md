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

- Backend running: `pnpm --filter backend dev` (localhost:3000)
- Web frontend running: `pnpm --filter web dev` (localhost:3000)
- Playwright browser installed: `pnpm exec playwright install`

## Output

Three output formats:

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

- E2E: 100% tests passed (or 95%+ with acceptable skips)
- Backend: All health checks OK, no error logs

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
Output: "Overall Status: PASS ✅ (42/42 E2E tests, backend healthy)"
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

      - name: Run Backend
        run: pnpm --filter backend dev &

      - name: Run Frontend
        run: pnpm --filter web dev &

      - name: Run QA Check
        run: pnpm run qa:check

      - name: Upload Report
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: qa-report
          path: qa-report.json
```

## Troubleshooting

**Q: E2E tests timeout**

- Backend not running? Start: `pnpm --filter backend dev`
- Port 3000 already in use? Check: `lsof -i :3000`

**Q: Backend health check fails**

- Database not accessible? Check PostgreSQL is running
- Wrong credentials in .env? Verify DATABASE_URL

**Q: Report generation empty**

- Check both skills returned valid JSON
- Ensure timestamps are ISO-8601 format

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
