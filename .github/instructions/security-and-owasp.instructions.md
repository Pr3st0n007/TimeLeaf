---
applyTo: '**'
description: 'Comprehensive secure coding standards based on OWASP Top 10 2025, with anti-patterns, detection regex, framework-specific fixes for modern web and backend frameworks, and AI/LLM security guidance.'
---
# Security Standards

Comprehensive security rules for web application development. Every anti-pattern includes a severity classification, detection method, OWASP 2025 reference, and corrective code examples.

**Severity levels:**
- **CRITICAL** — Exploitable vulnerability. Must be fixed before merge.
- **IMPORTANT** — Significant risk. Should be fixed in the same sprint.
- **SUGGESTION** — Defense-in-depth improvement.

---

## OWASP Top 10 — 2025 Quick Reference

| # | Category | Key Mitigation |
|---|----------|----------------|
| A01 | Broken Access Control | Auth middleware on every endpoint, RBAC, ownership checks |
| A02 | Security Misconfiguration | Security headers, no debug in prod, no default credentials |
| A03 | Software Supply Chain Failures | `npm audit`, lockfile integrity, SBOM, SLSA provenance |
| A04 | Cryptographic Failures | Argon2id/bcrypt for passwords, TLS everywhere, no secrets in code |
| A05 | Injection | Parameterized queries, input validation, no raw HTML with user input |
| A06 | Insecure Design | Threat modeling, secure design patterns, abuse case testing |
| A07 | Authentication Failures | Rate-limit login, secure session management, MFA |
| A08 | Software or Data Integrity Failures | SRI for CDN scripts, signed artifacts |
| A09 | Security Logging and Alerting Failures | Log security events, no PII in logs, correlation IDs |
| A10 | Mishandling of Exceptional Conditions | Handle all errors, no stack traces in prod, fail-secure |

---

## Injection Anti-Patterns (I1-I8)

### I1: SQL Injection via String Concatenation — CRITICAL (A05)

```typescript
// BAD
const result = await db.query(`SELECT * FROM users WHERE id = ${userId}`);

// GOOD — parameterized query
const result = await db.query('SELECT * FROM users WHERE id = $1', [userId]);
```

### I3: Command Injection — CRITICAL (A05)

```typescript
// BAD
execFileSync('sh', ['-c', `ls -la ${req.query.dir}`]);

// GOOD — async, arguments array, no shell, bounded
import { promisify } from 'node:util';
const pExecFile = promisify(execFile);
const { stdout } = await pExecFile('ls', ['-la', '--', dir], {
  timeout: 5_000,
  maxBuffer: 1 << 20,
});
```

### I5: SSRF via User-Controlled URLs — CRITICAL (A01)

```typescript
// GOOD — scheme allowlist + hostname allowlist + DNS/IP validation
const parsed = new URL(req.body.url);
if (parsed.protocol !== 'https:') throw new Error('Only HTTPS allowed');
const allowedHosts = ['api.example.com', 'cdn.example.com'];
if (!allowedHosts.includes(parsed.hostname)) throw new Error('Host not allowed');
const resolved = await dns.lookup(parsed.hostname, { all: true });
if (resolved.some(({ address }) => isPrivateIP(address))) throw new Error('Private IPs not allowed');
const data = await fetch(parsed.toString(), { redirect: 'error' });
```

### I6: Path Traversal — CRITICAL (A01)

```typescript
// GOOD
const basePath = '/data';
const filePath = path.resolve(basePath, req.params.filename);
if (!filePath.startsWith(basePath + path.sep)) throw new Error('Path traversal detected');
const file = fs.readFileSync(filePath);
```

### I4: XSS via Unsanitized HTML — CRITICAL (A05)

```typescript
// GOOD — sanitize with DOMPurify before rendering any raw HTML
import DOMPurify from 'dompurify';
const clean = DOMPurify.sanitize(userContent);
```

---

## Authentication Anti-Patterns (AU1-AU8)

### AU1: JWT Algorithm Confusion — CRITICAL (A07)

```typescript
// BAD — accepts any algorithm including "none"
const decoded = jwt.verify(token, secret);

// GOOD — enforce specific algorithm
const decoded = jwt.verify(token, publicKey, { algorithms: ['RS256'] });
```

### AU2: JWT Without Expiration — CRITICAL (A07)

```typescript
// BAD
const token = jwt.sign({ userId: user.id }, secret);

// GOOD — short-lived token
const token = jwt.sign({ userId: user.id }, secret, { expiresIn: '15m' });
```

### AU3: JWT in localStorage — IMPORTANT (A07)

```typescript
// BAD — accessible via XSS
localStorage.setItem('accessToken', token);

// GOOD — httpOnly cookie set by server
res.cookie('token', token, { httpOnly: true, secure: true, sameSite: 'strict' });
```

### AU4: Plaintext / Fast Hash for Passwords — CRITICAL (A04)

```typescript
// BAD
const sha256Hash = crypto.createHash('sha256').update(password).digest('hex');

// GOOD — Argon2id (OWASP recommended)
import { hash as argon2Hash, argon2id } from 'argon2';
const hashed = await argon2Hash(password, { type: argon2id, memoryCost: 65536, timeCost: 3 });
```

### AU5: Missing Brute-Force Protection on Login — CRITICAL (A07)

```typescript
// GOOD
import rateLimit from 'express-rate-limit';
const authLimiter = rateLimit({ windowMs: 15 * 60 * 1000, max: 5 });
app.post('/api/auth/login', authLimiter, loginHandler);
```

---

## Authorization Anti-Patterns (AZ1-AZ6)

### AZ1: Missing Auth Middleware on New Endpoints — CRITICAL (A01)

```typescript
// BAD
router.delete('/api/users/:id', deleteUser);

// GOOD
router.delete('/api/users/:id', authenticate, authorize('admin'), deleteUser);
```

### AZ3: IDOR (Insecure Direct Object Reference) — CRITICAL (A01)

```typescript
// GOOD — verify ownership
router.get('/api/orders/:orderId', authenticate, async (req, res) => {
  const order = await Order.findById(req.params.orderId);
  if (!order || order.userId !== req.user.id) {
    return res.status(404).json({ error: 'Not found' });
  }
  res.json(order);
});
```

### AZ4: Mass Assignment — CRITICAL (A01)

```typescript
// BAD
await User.findByIdAndUpdate(id, req.body);

// GOOD — explicitly pick allowed fields
const { name, email, avatar } = req.body;
await User.findByIdAndUpdate(id, { name, email, avatar });
```

### AZ5: Privilege Escalation via Role Parameter — CRITICAL (A01)

```typescript
// GOOD — ignore role from input
const { name, email, password } = req.body;
const user = await User.create({ name, email, password, role: 'user' });
```

---

## Secrets Anti-Patterns (S1-S6)

### S1: Hardcoded API Keys / Tokens — CRITICAL (A04)

```typescript
// BAD
const API_KEY = 'sk_live_abc123def456';

// GOOD
const API_KEY = process.env.API_KEY;
```

### S2: .env Committed to Git — CRITICAL (A04)

```gitignore
# .gitignore
.env
.env.local
.env.*.local
*.pem
*.key
```

### S3: Server Secrets Exposed to Client — CRITICAL (A02)

```bash
# BAD
NEXT_PUBLIC_DATABASE_URL=postgresql://...

# GOOD
DATABASE_URL=postgresql://...
NEXT_PUBLIC_API_URL=https://api.example.com
```

### S6: Sensitive Data in Error Responses — IMPORTANT (A10)

```typescript
// GOOD — generic error to client, details only in logs
app.use((err, req, res, _next) => {
  logger.error({ err, path: req.path, method: req.method });
  const isDev = process.env.NODE_ENV === 'development';
  res.status(500).json({
    error: 'Internal Server Error',
    ...(isDev && { message: err.message }),
  });
});
```

---

## Headers Anti-Patterns (H1-H8)

- **H1**: Missing Content-Security-Policy — IMPORTANT (A02)
- **H2**: CSP with `unsafe-inline` / `unsafe-eval` — IMPORTANT (A02) — Use nonce-based CSP instead
- **H3**: Missing Strict-Transport-Security — IMPORTANT (A02) — `max-age=31536000; includeSubDomains; preload`
- **H4**: Missing `X-Content-Type-Options: nosniff` — IMPORTANT (A02)
- **H5**: Missing `X-Frame-Options: DENY` — IMPORTANT (A02)
- **H8**: CORS Wildcard with Credentials — CRITICAL (A02)

```typescript
// GOOD — helmet.js (Express/Fastify)
import helmet from 'helmet';
app.use(helmet());
app.disable('x-powered-by');

// GOOD — explicit CORS
app.use(cors({
  origin: ['https://app.example.com', 'https://staging.example.com'],
  credentials: true,
}));
```

---

## API Anti-Patterns (AP1-AP6)

### AP1: New Endpoint Without Rate Limiting — IMPORTANT (A05)

Always add rate limiting to sensitive endpoints (auth, reset, registration).

### AP3: File Upload Without Validation — IMPORTANT (A05)

```typescript
const upload = multer({
  dest: 'uploads/',
  limits: { fileSize: 5 * 1024 * 1024 },
  fileFilter: (req, file, cb) => {
    const allowed = ['image/jpeg', 'image/png', 'image/webp'];
    cb(null, allowed.includes(file.mimetype));
  },
});
```

### AP6: Missing Request Body Size Limit — IMPORTANT (A05)

```typescript
app.use(express.json({ limit: '100kb' }));
```

---

## Framework-Specific: React / Next.js (RX1-RX4)

### RX1: Server Action Without Auth — CRITICAL (A01)

```typescript
'use server';
import { auth } from '@/auth';
export async function deleteUser(id: string) {
  const session = await auth();
  if (!session?.user || session.user.role !== 'admin') throw new Error('Unauthorized');
  await db.user.delete({ where: { id } });
}
```

### RX3: RSC Serialization Leaking Data — IMPORTANT (A01)

Pick only needed fields before passing DB objects to Client Components.

---

## Framework-Specific: Express/Fastify (EX1-EX4)

```typescript
import helmet from 'helmet';
app.use(helmet());
app.disable('x-powered-by');
app.use(express.json({ limit: '100kb' }));

res.cookie('session', value, {
  httpOnly: true, secure: true, sameSite: 'strict', maxAge: 3600000, path: '/',
});
```

---

## AI/LLM Security Anti-Patterns (AI1-AI3)

### AI1: Prompt Injection via User Input — CRITICAL (A05)

```typescript
// BAD — user input directly in prompt
const response = await llm.complete(`Summarize this: ${userInput}`);

// GOOD — structured input with system/user message separation
const response = await llm.complete({
  system: "You are a summarization assistant. Only summarize the provided text.",
  user: userInput,
});
```

### AI2: LLM Output Used in SQL/Shell Without Sanitization — CRITICAL (A05)

Never trust LLM output as safe. Treat it as untrusted user input — parameterize queries, escape shell arguments.

### AI3: Missing Output Validation from LLM Responses — IMPORTANT (A08)

Validate LLM output against expected schemas (Zod, JSON Schema) before using in application logic.

---

## Logging Anti-Patterns (L1-L4)

### L2: Sensitive Data in Logs — CRITICAL (A09)

```typescript
import pino from 'pino';
const logger = pino({ redact: ['req.headers.authorization', 'req.body.password'] });
```

---

## Security Checklist

### Authentication and Sessions
- [ ] Passwords hashed with Argon2id or bcrypt (cost >= 12)
- [ ] JWT signed with RS256/ES256, algorithm enforced on verify
- [ ] Access tokens expire in <= 15 minutes
- [ ] Refresh tokens: one-time use, rotated, stored in httpOnly cookie
- [ ] Rate limiting on login, registration, and password reset
- [ ] Session regenerated after authentication

### Authorization
- [ ] Every API endpoint has auth middleware
- [ ] Ownership checks on all resource access (prevent IDOR)
- [ ] Server-side authorization (frontend guards are UX only)
- [ ] Mass assignment prevented (explicit field selection)

### Input and Output
- [ ] All user input validated server-side (zod/joi/class-validator)
- [ ] Parameterized queries for all database operations
- [ ] HTML output sanitized (DOMPurify) when rendering user content
- [ ] Error responses do not expose stack traces in production

### Secrets
- [ ] No hardcoded secrets in source code
- [ ] `.env` files in `.gitignore`
- [ ] Server secrets not exposed to client (no NEXT_PUBLIC_ on secrets)

### Headers
- [ ] Content-Security-Policy configured
- [ ] Strict-Transport-Security with preload
- [ ] CORS restricted to known origins

### Dependencies
- [ ] `npm audit` passing in CI
- [ ] Lockfile committed and verified with `npm ci`

### Logging
- [ ] Security events logged (auth failures, access denied, rate limits)
- [ ] No sensitive data in logs (passwords, tokens, PII)
