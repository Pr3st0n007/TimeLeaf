---
name: devops-rollout-plan
description: "Generate comprehensive, production-ready rollout plans with preflight checks, deployment steps, verification signals, and rollback procedures. Follows DevOps best practices including staged rollouts, monitoring tiers, and communication plans. Triggers on: create rollout plan, deployment plan, release plan, how to deploy, rollback procedure, deployment checklist."
argument-hint: "[describe what you are deploying: service name, type of change, target environment, and any special considerations]"
---

# DevOps Rollout Plan Generator

Generate a comprehensive rollout plan for:

```
${selection}
```

---

## CRITICAL SAFETY RULES

1. **Never deploy on Friday afternoon or before holidays** — no one available to handle incidents
2. **Always test the rollback procedure** before deploying to production
3. **Staged rollout is required** for changes affecting > 10% of users
4. **Database migrations must be backward-compatible** — deploy code first, then migrate
5. **All rollback steps must be pre-validated** in staging before the production deployment window

---

## Output Template

Generate a rollout plan with all 10 sections below:

---

## 1. Executive Summary

| Field | Details |
|-------|---------|
| **Service** | [service name] |
| **Change Type** | [feature / bug fix / security patch / infrastructure / database migration] |
| **Risk Level** | [LOW / MEDIUM / HIGH / CRITICAL] |
| **Deployment Window** | [date, time, timezone — avoid Friday PM and pre-holidays] |
| **Expected Duration** | [estimated deployment duration] |
| **Rollback Duration** | [estimated rollback duration] |
| **Deployment Lead** | [name / handle] |
| **On-Call Engineer** | [name / handle] |

**Risk Assessment:**
- Impact of failure: [describe blast radius]
- Probability of failure: [LOW / MEDIUM / HIGH]
- Rollback complexity: [EASY / MODERATE / COMPLEX]

---

## 2. Prerequisites and Approvals

**Required before deployment window opens:**

- [ ] Code review approved by ≥ 2 engineers
- [ ] All CI/CD checks passing (tests, lint, security scan)
- [ ] Staging deployment verified (deployed to staging ≥ 24h ago)
- [ ] Database migration tested in staging with production-size dataset
- [ ] Rollback procedure tested in staging
- [ ] Product owner sign-off for user-facing changes
- [ ] Security team sign-off for auth/data changes
- [ ] Monitoring dashboards and alerts configured
- [ ] On-call engineer briefed and available
- [ ] Customer support notified of potential impact

---

## 3. Preflight Checks

Execute immediately before starting deployment:

```bash
# System health
curl -f https://[service-url]/health
# Expected: HTTP 200, {"status": "healthy"}

# Check current version
curl https://[service-url]/version
# Record: ________________

# Verify database connectivity
psql $DATABASE_URL -c "SELECT 1"

# Check recent error rate (last 15 min)
# Alert if error rate > baseline

# Verify disk space
df -h /var/lib/postgresql/data
# Alert if < 20% free

# Confirm feature flags are in expected state
# List any flags to toggle during rollout

# Verify backup is current
# Check: last backup timestamp < 1 hour ago
```

---

## 4. Step-by-Step Rollout

Provide numbered steps with exact commands:

### Phase 1: Pre-Deployment (T-30 min)

```bash
# 1. Create deployment tag
git tag v[X.Y.Z] && git push origin v[X.Y.Z]

# 2. Notify team channel
# Post: "🚀 Starting deployment of [service] v[X.Y.Z] at [time]"

# 3. Enable maintenance mode (if applicable)
# [command or UI steps]
```

### Phase 2: Database Migration (if applicable)

**Apply BEFORE deploying new code only if migration is backward-compatible:**

```bash
# 4. Run migration
npm run db:migrate
# or: flyway migrate

# 5. Verify migration applied
psql $DATABASE_URL -c "\d [changed_table]"
```

### Phase 3: Application Deployment

```bash
# 6. Deploy to production
# [specific deployment command for your platform]
# Examples:
# - kubectl apply -f k8s/production/
# - docker compose pull && docker compose up -d
# - gh workflow run deploy.yml -f environment=production

# 7. Wait for rollout to complete
kubectl rollout status deployment/[service-name] --timeout=300s
```

### Phase 4: Traffic Migration (if staged rollout)

```bash
# 8. Start with 10% traffic
# [configure load balancer / feature flag]

# 9. Monitor for 5 minutes — see verification signals

# 10. Increase to 50% if metrics look healthy

# 11. Increase to 100%
```

---

## 5. Verification Signals

Monitor these signals after each deployment phase. Abort and rollback if any threshold is breached:

### T+0 to T+2 minutes (Immediate health check)
- [ ] `/health` endpoint returns HTTP 200
- [ ] Application logs show no ERROR or FATAL entries
- [ ] New pods/containers are in Running state
- [ ] Zero 5xx responses in last 60 seconds

### T+2 to T+5 minutes (Functional verification)
- [ ] Smoke test: [describe critical user flow to manually verify]
- [ ] Error rate within 1% of baseline
- [ ] P50 latency within 10% of baseline
- [ ] Database connection pool healthy

### T+5 to T+15 minutes (Stability check)
- [ ] P95 latency within 20% of baseline
- [ ] No memory leak (memory stable or trending down)
- [ ] Background jobs processing normally
- [ ] No unexpected database slow queries

### T+15 minutes and beyond (Sustained health)
- [ ] Error rate matches pre-deployment baseline
- [ ] All critical user journeys working (confirmed by automated E2E tests)
- [ ] Business metrics (signups, events created, etc.) within expected range

---

## 6. Rollback Procedure

**Trigger rollback immediately if:**
- Error rate > 5% above baseline for > 2 minutes
- P95 latency > 2x baseline for > 5 minutes
- Any CRITICAL error in logs
- Database migration causes data integrity issues
- On-call engineer judgment call

### Rollback Steps

```bash
# 1. Announce rollback
# Post: "⚠️ Rolling back [service] v[X.Y.Z] due to [reason]"

# 2. Revert application to previous version
# [exact rollback command — e.g.:]
kubectl rollout undo deployment/[service-name]
# or: git revert [commit] && git push && [trigger CI/CD]

# 3. Wait for rollback to stabilize
kubectl rollout status deployment/[service-name]

# 4. Revert database migration (if applicable)
# ⚠️ Only if rollback migration was tested and is safe
npm run db:migrate:rollback

# 5. Verify rollback
curl https://[service-url]/health
curl https://[service-url]/version  # Should match previous version

# 6. Confirm error rate returning to baseline
```

**Rollback owner:** [name] is responsible for executing rollback steps.

---

## 7. Communication Plan

### Before Deployment

| Audience | Channel | Message | When |
|----------|---------|---------|------|
| Engineering team | Slack #engineering | Deployment starting | T-30 min |
| Support team | Slack #support | Brief on potential user impact | T-60 min |
| Stakeholders | Email | Release notes (for significant features) | T-24h |

### During Deployment

Post status updates every 5 minutes to #deployments channel.

### After Successful Deployment

- Post completion message with version deployed and duration
- Update changelog / release notes
- Close deployment tracking ticket

### If Rollback Occurs

- Immediate notice to #incidents channel
- Stakeholder notification within 15 minutes
- Post-mortem scheduled within 48 hours

---

## 8. Post-Deployment Tasks

Complete within 1 hour of successful deployment:

- [ ] Update deployment log (version, time, who deployed)
- [ ] Merge deployment notes into `CHANGELOG.md`
- [ ] Tag release in GitHub: `git tag v[X.Y.Z]`
- [ ] Update internal documentation if APIs changed
- [ ] Verify alerting rules are correct for new version
- [ ] Close deployment tracking issue
- [ ] Notify support team deployment is complete

---

## 9. Contingency Plans

### Database Migration Failure

1. Do NOT rollback code if migration is partially applied
2. Assess whether partial migration leaves DB in consistent state
3. Contact DBA
4. Apply compensating migration or restore from backup (last resort)

### Deployment Timeout

1. Check pod/container logs for startup errors
2. Verify resource limits (CPU/memory) are sufficient
3. Check for missing environment variables or secrets
4. Roll back if startup does not complete within 10 minutes

### External Dependency Failure

1. Check status pages for dependencies (Stripe, SendGrid, etc.)
2. Verify circuit breakers are activating correctly
3. Enable graceful degradation mode if available
4. Communicate impact to users if degradation is visible

---

## 10. Contact Information

| Role | Name | Contact | Escalation |
|------|------|---------|-----------|
| Deployment Lead | [name] | [Slack/phone] | Primary contact |
| On-Call Engineer | [name] | [Slack/phone] | Technical escalation |
| DBA | [name] | [Slack/phone] | Database issues |
| Product Owner | [name] | [Slack/phone] | Business impact decisions |
| Incident Commander | [name] | [Slack/phone] | P0/P1 incidents |

**Incident Response:** If a P0/P1 incident is declared, immediately page the incident commander via [PagerDuty/OpsGenie].
