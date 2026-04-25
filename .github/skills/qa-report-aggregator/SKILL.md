---
name: qa-report-aggregator
description: "Aggregate E2E test results and backend health check results into a comprehensive QA report. Generates summary, identifies patterns, recommends actions. Triggers on: aggregate qa results, qa report, combine test results, qa summary, full qa report."
---

# QA Report Aggregator

Combine results from E2E testing and backend health checks into a comprehensive QA report with actionable insights.

## Input

Receives structured results from both parallel tasks:

1. **E2E Test Results** (from `e2e-qa-runner`)

   ```json
   {
     "status": "passed|failed",
     "summary": { "total": 42, "passed": 40, "failed": 2 },
     "failures": [{ "name": "...", "error": "...", "file": "..." }]
   }
   ```

2. **Backend Health Check** (from `backend-health-check`)
   ```json
   {
     "status": "healthy|unhealthy",
     "checks": { "service_status": {...}, "database": {...} },
     "errors": [ { "timestamp": "...", "message": "..." } ]
   }
   ```

## Report Generation

Generate comprehensive QA report with sections:

### 1. Executive Summary

- ✅ Overall QA Status: PASS | FAIL | PARTIAL
- 📊 Key Metrics:
  - E2E Test Success Rate: 95% (40/42 passed)
  - Backend Health: OK
  - Uptime: 100%
  - Response time p95: 250ms

### 2. E2E Test Results

- ✅ Passed: 40 tests
- ❌ Failed: 2 tests with details
- 📈 Features coverage: Calendar (✓), Tasks (✓), Shared Calendars (✓), etc.

### 3. Backend Health Report

- 🟢 Service Status: OK
- 🟢 Database: Connected
- 🟢 Auth Endpoint: Working
- 📊 Response times: [endpoint results]
- ⚠️ Warnings: [if any]
- ❌ Errors: [if any]

### 4. Cross-Functional Analysis

**Correlation check** — Do E2E failures correlate with backend issues?

- Example: "Event creation tests failing + slow DB queries → likely database issue"

### 5. Recommendations & Next Steps

- If E2E failed: which tests to debug first
- If backend unhealthy: which services to restart/investigate
- If all pass: green light for deployment

## Output Formats

### HTML Report

Professional HTML report suitable for:

- Email distribution
- Slack posting
- Dashboard embedding

### JSON Report

```json
{
  "timestamp": "2026-04-25T14:30:00Z",
  "overall_status": "PASS|FAIL|PARTIAL",
  "overall_score": 95,
  "e2e_summary": { "total": 42, "passed": 40, "failed": 2 },
  "backend_summary": { "status": "healthy", "response_time_p95_ms": 250 },
  "failures": [{ "source": "e2e|backend", "name": "...", "error": "..." }],
  "recommendations": ["..."],
  "generated_at": "2026-04-25T14:30:00Z",
  "duration_seconds": 157
}
```

### Slack Notification

Concise message with:

- Overall status emoji (✅/❌)
- Pass/fail counts
- Critical failures (if any)
- Link to full report

## Integration

This skill is called by the **QA-Orchestrator Agent** after both `e2e-qa-runner` and `backend-health-check` complete.

**Flow:**

```
QA-Orchestrator
├─ E2E Runner ──┐
├─ Backend Check ──┼─→ QA Report Aggregator ─→ Output (HTML/JSON/Slack)
```
