# TimeLeaf Agents & Skills Directory

Zentrale Übersicht aller verfügbaren Agents und Skills für das TimeLeaf-Projekt.

---

## 🤖 Agents (Orchestration & Workflows)

### qa-orchestrator ⭐ **Neu**

**Comprehensive QA automation** — Run E2E tests + backend health checks in parallel, then generate unified report.

- **Triggers**: `run full qa`, `qa check`, `test and verify backend`, `end-to-end qa`
- **Execution Pattern**: Parallelization (both tasks run simultaneously)
- **Output**: JSON report + HTML report + optional Slack notification
- **Runtime**: ~2–3 minutes (both tasks in parallel)
- **Use Case**:
  - Before deployment
  - Continuous monitoring
  - Feature verification
  - Production validation

**Flow:**

```
E2E Tests (Playwright)  ─┐
                         ├─→ Report Aggregator ─→ HTML/JSON/Slack
Backend Health Check ───┘
```

---

### backlog-orchestrator

**Backlog → parallel cloud agents** — Scans open issues, groups them into conflict-free waves via a code-based file map, and after one approval dispatches wave 1 to Copilot cloud agents (`gh agent-task create --custom-agent timeleaf-implementation`).

- **Triggers**: `plan waves`, `scan backlog`, `dispatch cloud agents`, `next wave`
- **Arguments**: `android | backend | web`, `dry-run`, `issues:#201,#209`
- **State**: Stateless — recomputed from GitHub; dispatched issues get `in progress` + a task-link comment, failed dispatches get `agent-ready`
- **Environment**: `.github/workflows/copilot-setup-steps.yml` preinstalls Node/pnpm, JDK 17/Gradle and Postgres for cloud agents

---

### timeleaf-implementation

**Full-stack implementation** — Build features, scaffold code, implement backend/frontend/Android. Knows all 4 phases.

- **Triggers**: `implement TimeLeaf`, `build feature`, `write backend code`, `phase 1/2/3/4`
- **Scope**: Backend (Fastify), Frontend (Next.js), Android (Kotlin), Infrastructure
- **Use Case**: Implementing new features, scaffolding services

---

### timeleaf-concept-architect

**Architecture & design** — Create concept documents, data models, API contracts, tech decisions.

- **Triggers**: `design architecture`, `create concept`, `write tech spec`
- **Output**: Comprehensive concept document (ADR format)
- **Use Case**: Project planning, architectural decisions

---

## 🛠️ Skills (Reusable Task Modules)

### QA & Testing

#### e2e-qa-runner ⭐ **Neu**

Execute all Playwright E2E tests for the TimeLeaf web app.

- **Tests**: Auth, Calendar, Tasks, Shared Calendars, Sync, Permissions
- **Output**: JSON with pass/fail counts, failure details, duration
- **Invoked by**: `qa-orchestrator` (as Task 1)

#### backend-health-check ⭐ **Neu**

Non-destructive health checks on backend: HTTP endpoints, database, logs, response times.

- **Checks**: Service status, DB connectivity, auth endpoint, API response times
- **Output**: JSON with health status, error logs, warnings, metrics
- **Invoked by**: `qa-orchestrator` (as Task 2)

#### qa-report-aggregator ⭐ **Neu**

Combine E2E + backend results into comprehensive QA report.

- **Input**: Results from both E2E and Backend health checks
- **Output**: HTML report, JSON summary, Slack notification
- **Invoked by**: `qa-orchestrator` (as Task 3)

#### playwright-generate-test

Generate a complete, verified Playwright test by navigating the live app and inspecting real DOM.

- **Use**: Create new E2E tests for specific user flows
- **Advantage**: Uses real locators (role-based), not assumptions

---

### Implementation & Code Generation

#### multi-stage-dockerfile

Create optimized multi-stage Dockerfiles for any language/framework.

#### timeleaf-backend

Implement Fastify backend services: auth, calendar, events, tasks, sync, notifications.

#### timeleaf-web

Implement Next.js frontend: auth pages, calendar views, task board, conflict dialogs.

#### timeleaf-android

Implement Kotlin Compose Android app: offline-first sync, Room database, WorkManager.

#### timeleaf-infra

Set up self-hosting infrastructure: Docker Compose, Caddy, GitHub Actions, backup/restore.

---

### Data & Design

#### data-model-design

Design PostgreSQL schemas with proper normalization, indexing, constraints.

#### api-contract-design

Design REST API contracts with OpenAPI examples, auth flows, error codes, versioning.

---

### Security & Code Review

#### security-review

AI-powered scanner for OWASP Top 10 vulnerabilities, secrets, dependencies.

#### postgresql-code-review

Expert PostgreSQL review: schemas, queries, triggers, RLS, performance issues.

#### sql-code-review

Universal SQL review (MySQL, PostgreSQL, SQL Server, Oracle).

---

### Optimization

#### postgresql-optimization

Optimize PostgreSQL queries, analyze EXPLAIN plans, recommend indexes.

#### sql-optimization

Universal SQL optimization across all major databases.

---

### DevOps & Operations

#### devops-rollout-plan

Generate production-ready rollout plans with preflight checks, verification signals, rollback procedures.

#### dependabot

Configure GitHub Dependabot for automated dependency updates with grouping strategies.

---

## 🔄 Recommended QA Workflow

### Step 1: During Development

```
Developer: "Test this calendar feature with Playwright"
↓
Use: playwright-generate-test skill
↓
Generate verified E2E test for specific flow
```

### Step 2: Before Merging PR

```
Developer: "Run full QA to verify my changes"
↓
Use: qa-orchestrator agent
↓
E2E + Backend checks run in parallel
↓
Report generated automatically
```

### Step 3: Before Deployment

```
DevOps: "Verify production is ready"
↓
Use: qa-orchestrator agent (production environment)
↓
If PASS: Deploy
If FAIL: Investigate & fix
```

### Step 4: Continuous Monitoring (Optional)

```
Configure GitHub Actions workflow (qa.yml)
↓
Runs QA check on every push to main/develop
↓
Auto-posts status to Slack
↓
Reports emailed daily
```

---

## 📊 Skills Relationship Map

```
┌─────────────────────────────────────────────────────────┐
│ PROJECT INITIALIZATION                                  │
├──────────────────┬──────────────────┬──────────────────┤
│ Architecture     │ Data Model       │ API Contracts    │
│ (timeleaf-       │ (data-model-     │ (api-contract-   │
│  concept-        │  design)         │  design)         │
│  architect)      │                  │                  │
└────────┬─────────┴────────┬─────────┴────────┬─────────┘
         │                  │                  │
┌────────▼──────────────────▼──────────────────▼─────────┐
│ IMPLEMENTATION                                         │
├──────────────┬──────────────┬──────────────┬───────────┤
│ Backend      │ Frontend     │ Android      │ Infra     │
│ (timeleaf-   │ (timeleaf-   │ (timeleaf-   │ (timeleaf-│
│  backend)    │  web)        │  android)    │  infra)   │
└──────┬───────┴──────┬───────┴──────┬───────┴────┬──────┘
       │              │              │            │
┌──────▼──────────────▼──────────────▼────────────▼──────┐
│ QA & TESTING                                           │
├────────────────┬──────────────────┬──────────────────┤
│ E2E Testing    │ Backend Health   │ Report           │
│ (e2e-qa-       │ (backend-health- │ (qa-report-      │
│  runner)       │  check)          │  aggregator)     │
└────────┬───────┴────────┬─────────┴────────┬─────────┘
         │                │                  │
         └────────────────┼──────────────────┘
                          │
                 ┌────────▼─────────┐
                 │ QA-ORCHESTRATOR  │
                 │ (Parallel exec)  │
                 └──────────────────┘
```

---

## 📝 Quick Reference: When to Use What

| Situation                               | Agent/Skill                  |
| --------------------------------------- | ---------------------------- |
| I want to test ONE user workflow        | `playwright-generate-test`   |
| I want to run FULL QA before deployment | `qa-orchestrator` ⭐         |
| I want to check if backend is healthy   | `backend-health-check`       |
| I want to implement a new feature       | `timeleaf-implementation`    |
| I want to design the architecture       | `timeleaf-concept-architect` |
| I want to find security issues          | `security-review`            |
| I want to deploy to production          | `devops-rollout-plan`        |
| I want to optimize a slow query         | `postgresql-optimization`    |
| I want to set up self-hosting           | `timeleaf-infra`             |

---

## 🚀 Getting Started with QA-Orchestrator

### First Time Setup

1. **Ensure prerequisites are met:**

   ```bash
   # Check backend running
   pnpm --filter backend dev &

   # Check frontend running
   pnpm --filter web dev &

   # Install Playwright browsers
   pnpm exec playwright install
   ```

2. **Run QA check:**

   ```
   Ask: "Run full QA for TimeLeaf"
   ```

3. **Review report:**
   - Console output for quick status
   - JSON report for detailed analysis
   - HTML report for sharing

### Modes of Use

- **Interactive**: Ask in Copilot Chat, get real-time feedback
- **CI/CD**: Integrate into GitHub Actions (see qa.yml example)
- **Scheduled**: Daily/weekly automated checks

---

## 📚 Documentation Files

- [qa-orchestrator.agent.md](.agents/qa-orchestrator.agent.md) — Main QA agent
- [e2e-qa-runner/SKILL.md](.skills/e2e-qa-runner/SKILL.md) — E2E test execution
- [backend-health-check/SKILL.md](.skills/backend-health-check/SKILL.md) — Backend verification
- [qa-report-aggregator/SKILL.md](.skills/qa-report-aggregator/SKILL.md) — Report generation
- [playwright-typescript.instructions.md](.instructions/playwright-typescript.instructions.md) — E2E test best practices
- [security-and-owasp.instructions.md](.instructions/security-and-owasp.instructions.md) — Security standards
- [timeleaf-concept.md](.concepts/timeleaf-concept.md) — Architecture & design decisions

---

## ✅ Success Checklist

After setting up QA-Orchestrator:

- [ ] Backend running locally
- [ ] Frontend running locally
- [ ] Playwright browsers installed
- [ ] First QA check executed successfully
- [ ] Report generated and reviewed
- [ ] Team notified of QA setup
- [ ] CI/CD workflow configured (optional)

---

**Last Updated:** 2026-04-25  
**QA-Orchestrator Version:** 1.0 (Beta)
