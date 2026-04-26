---
name: security-review
description: "AI-powered security scanner that traces data flows, identifies OWASP Top 10 vulnerabilities, scans for secrets, reviews dependencies, and generates a prioritized security report with patches. Triggers on: security review, security audit, find vulnerabilities, check for security issues, scan for secrets, OWASP review."
argument-hint: "[optionally specify scope: file path, feature, or 'full' for entire codebase]"
---

# Security Review

Perform a systematic security audit of the codebase using the 8-step workflow below.

**Scope:** `${selection}` _(if empty, review the entire current codebase)_

---

## 8-Step Security Audit Workflow

### Step 1: Scope Resolution

Identify and list:
- All entry points: HTTP endpoints, CLI commands, message queue consumers, cron jobs, webhooks
- Data sources: databases, external APIs, file system, environment variables
- Data sinks: databases, external APIs, file system, emails, logs
- Authentication and authorization boundaries

### Step 2: Dependency Audit

Scan dependency manifests for known CVEs:

**Files to check:** `package.json`, `package-lock.json`, `yarn.lock`, `pnpm-lock.yaml`, `requirements.txt`, `go.mod`, `Gemfile.lock`, `pom.xml`

```bash
# Node.js
npm audit --audit-level=moderate

# Python
pip-audit

# Go
govulncheck ./...
```

Flag:
- Any dependency with a **CRITICAL** or **HIGH** CVE
- Dependencies that haven't been updated in > 6 months in security-sensitive areas
- Deprecated packages with no maintained successor

### Step 3: Secrets Scan

Search **all files including CI/CD configs, Dockerfiles, and test files** for:

Patterns to detect:
- Hardcoded passwords: `password = "..."`, `passwd: ...`
- API keys: `api_key`, `apiKey`, `API_KEY` with non-env values
- Private keys: `-----BEGIN RSA PRIVATE KEY-----`
- JWT secrets: `JWT_SECRET = "..."` (not from env)
- Database connection strings with embedded credentials
- AWS/GCP/Azure credentials
- `.env` files committed to the repository

**Automatically flag:**
- Any string that matches a known credential pattern not sourced from `process.env`, `os.environ`, or a secrets manager

### Step 4: Vulnerability Deep Scan

#### 4a. Injection Vulnerabilities (OWASP A05)

- **SQL Injection:** String concatenation in queries — must use parameterized queries
- **Command Injection:** `exec(userInput)`, `shell.exec(...)` — must use argument arrays
- **Path Traversal:** Unsanitized file paths — must validate against allowed base directory
- **SSRF:** User-controlled URLs fetched server-side — must validate scheme + hostname allowlist
- **XSS:** Unsanitized HTML rendered — must use `DOMPurify` or framework escaping
- **SSTI:** Template string injection — must not use `eval` or dynamic template construction

#### 4b. Authentication Issues (OWASP A07)

- Missing auth middleware on endpoints
- JWT: `algorithm: 'none'` not enforced, missing expiry
- Passwords stored without proper hashing (bcrypt/Argon2id)
- Session not invalidated on logout
- No rate limiting on authentication endpoints
- Missing MFA for privileged operations

#### 4c. Authorization Issues (OWASP A01)

- IDOR: Missing ownership checks on resource access
- Privilege escalation: Role accepted from user input
- Mass assignment: `update(req.body)` without field allowlist
- Missing authorization on new endpoints

#### 4d. Data Handling Issues (OWASP A04)

- PII stored unencrypted
- Sensitive data in URL query parameters (appears in logs)
- Sensitive data in logs
- Insecure cookie flags (missing `httpOnly`, `secure`, `sameSite`)

#### 4e. Cryptographic Issues (OWASP A04)

- Weak algorithms: MD5, SHA1 for passwords, DES/RC4 for encryption
- Hardcoded encryption keys or IVs
- Missing TLS certificate validation

#### 4f. Business Logic Issues

- Missing rate limiting on resource-intensive operations
- Price/quantity manipulation (client-supplied values used directly)
- Time-of-check-to-time-of-use (TOCTOU) race conditions
- Missing idempotency on financial operations

### Step 5: Cross-File Data Flow Analysis

Trace the data flow for the top 3 highest-risk entry points end-to-end:

```
[User Input] → [Validation?] → [Business Logic] → [Database/External API]
                     ↓
              [Sanitized / Parameterized?]
```

Identify where untrusted data:
1. Enters the application
2. Is (or is not) validated
3. Reaches a dangerous sink (DB, shell, file system, HTML output)

### Step 6: Self-Verification

Before reporting, verify each finding by:
1. Confirming the vulnerable code path is reachable (not dead code)
2. Checking if a mitigation already exists elsewhere (e.g., middleware, input validation layer)
3. Distinguishing actual vulnerabilities from theoretical ones

**Do not report** findings that are not reachable or already mitigated.

### Step 7: Security Report

Output a structured report:

---

## Security Report

### Executive Summary
- Total findings: [N]
- Critical: [N] | High: [N] | Medium: [N] | Low: [N] | Info: [N]
- Top risk area: [brief description]

### Findings

For each finding:

```
ID: SEC-001
SEVERITY: CRITICAL | HIGH | MEDIUM | LOW | INFO
OWASP: A0X - Category Name
LOCATION: src/api/users.ts:45
CWE: CWE-89 (SQL Injection)

DESCRIPTION:
[What the vulnerability is and why it matters]

PROOF OF CONCEPT:
[How an attacker could exploit this — no weaponized exploit code]

VULNERABLE CODE:
[Snippet of the problematic code]

REMEDIATION:
[Specific fix with code example]
```

### Dependency Vulnerabilities

| Package | Version | CVE | Severity | Fix Version |
|---------|---------|-----|----------|-------------|

### Secrets Found

| File | Line | Pattern | Action Required |
|------|------|---------|-----------------|

### Step 8: Propose Patches

For **CRITICAL** and **HIGH** findings, generate ready-to-apply patch code.

**Important:** Do not auto-apply patches — present them for review. Each patch must:
- Fix the root cause, not just the symptom
- Not break existing tests
- Follow the existing code style

---

## Severity Reference

| Level | Definition | SLA |
|-------|-----------|-----|
| CRITICAL | Immediately exploitable, data loss or full compromise | Fix before merge |
| HIGH | Exploitable with user interaction or specific conditions | Fix this sprint |
| MEDIUM | Defense-in-depth improvement, limited direct exploitability | Fix next sprint |
| LOW | Minor issues, hardening opportunities | Backlog |
| INFO | Configuration improvement, best practice | Optional |
