---
name: backend-health-check
description: "Check TimeLeaf backend health: test HTTP endpoints, inspect logs for errors, verify database connectivity, check authentication. Triggers on: check backend health, backend status check, verify backend, test api endpoints, backend errors, check logs backend."
---

# Backend Health Check

Verify TimeLeaf backend service is running correctly by testing HTTP endpoints, checking logs, and validating database connectivity.

## Scope

This skill performs **non-destructive health checks** on the running backend:

- ✅ HTTP endpoint connectivity (health check endpoint)
- ✅ Authentication flow (login endpoint)
- ✅ Database connectivity (query test)
- ✅ Error log inspection (last 50 errors)
- ✅ Response time metrics
- ⚠️ Warning log inspection (potential issues)

## Health Checks Performed

### 1. Service Status

```bash
curl -s http://localhost:3000/health
```

Expected: `{ "status": "ok" }`

### 2. Database Connectivity

Test database query via `/api/health/db` endpoint (if available) or:

```bash
psql -U timeleaf -d timeleaf_db -c "SELECT 1"
```

### 3. Authentication Test

Attempt login with test user:

```bash
curl -X POST http://localhost:3000/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"test@example.com","password":"password"}'
```

### 4. Endpoint Response Times

Test critical API endpoints:

- `GET /api/calendars` — list calendars
- `GET /api/events?start=2026-04-25` — fetch events
- `GET /api/tasks?status=pending` — fetch tasks

### 5. Log Inspection

Check backend logs for:

- ❌ Errors (level=error) — last 50 entries
- ⚠️ Warnings (level=warn) — suspicious patterns
- Unhandled exceptions

## Output Format

Return structured JSON with:

```json
{
  "timestamp": "2026-04-25T14:30:00Z",
  "status": "healthy|unhealthy",
  "checks": {
    "service_status": { "status": "ok", "response_time_ms": 45 },
    "database": { "status": "ok", "response_time_ms": 120 },
    "auth": { "status": "ok", "response_time_ms": 250 },
    "endpoints": [
      { "path": "/api/calendars", "status": 200, "response_time_ms": 85 }
    ]
  },
  "errors": [
    {
      "timestamp": "2026-04-25T14:28:15Z",
      "message": "Connection pool exhausted",
      "file": "db.ts:234"
    }
  ],
  "warnings": [
    {
      "timestamp": "2026-04-25T14:29:00Z",
      "message": "Slow query detected: 2.5s"
    }
  ],
  "duration_seconds": 12
}
```

## Integration

This skill is typically called by the **QA-Orchestrator Agent** as one of two parallel tasks.

**Related skills:**

- `e2e-qa-runner` — runs in parallel for full QA cycle
- `qa-report-aggregator` — aggregates this output with E2E results
