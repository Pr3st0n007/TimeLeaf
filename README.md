# TimeLeaf

A self-hosted shared calendar and task management app for families and small teams.

## Stack

| Layer              | Choice                                           |
| ------------------ | ------------------------------------------------ |
| Frontend           | Next.js 15 + TypeScript                          |
| Backend            | Node.js 22 + Fastify 5 + TypeScript              |
| Database           | PostgreSQL 16                                    |
| Android            | Kotlin + Jetpack Compose                         |
| Reverse Proxy      | Caddy 2                                          |
| Auth               | JWT (RS256) + rotating refresh tokens + Argon2id |
| Deployment         | Docker Compose                                   |
| Realtime           | SSE + polling fallback                           |
| Push Notifications | ntfy.sh (self-hosted) + UnifiedPush              |

## Project Structure

```
timeleaf/
├── packages/
│   ├── shared/        # Zod schemas, API DTOs, error contracts
│   └── backend/       # Fastify API server
├── apps/
│   └── web/           # Next.js App Router frontend
├── android/           # Kotlin + Jetpack Compose
├── infrastructure/    # Docker Compose, Caddy, scripts
└── .github/
    └── workflows/     # CI/CD pipelines
```

## Getting Started

### Prerequisites

- Node.js 22+
- pnpm 9+
- Docker + Docker Compose

### Development

```bash
# Install dependencies
pnpm install

# Copy env template
cp infrastructure/.env.example infrastructure/.env
# Edit .env with your JWT keys and passwords

# Start dependencies (run the backend locally below)
docker compose -f infrastructure/docker-compose.yml up -d postgres ntfy

# Build shared package
pnpm --filter @timeleaf/shared build

# Start backend in dev mode
pnpm --filter @timeleaf/backend dev

# Start web in dev mode
pnpm --filter @timeleaf/web dev

# Delete all dockder data
docker compose down --volumes --remove-orphans

# Open http://localhost:3001/setup for first-run bootstrap
# (create first admin + initial calendar)
```

When running inside the VS Code dev container, connect it to the Compose
network after starting the dependencies:

```bash
docker network connect infrastructure_default "$(hostname)"
```

Skip this command if Docker reports that the container is already connected.
In `infrastructure/.env`, change only the database URL's host and port from
`localhost:5435` to `postgres:5432`, preserving the credentials and database name.
Restart the local backend after changing the environment file. The web app can
keep using `http://localhost:3000` when the backend runs in the same dev container.
For development directly on the Docker host, keep `localhost:5435` instead.

### First-Run Setup and Registration Policy

- On a fresh installation, user registration is blocked until initial setup is completed.
- Initial setup is completed at `/setup` and creates:
  - the first global admin user
  - the initial calendar
  - the initial registration policy
- After setup, admins can control registration in Settings > Admin:
  - `allow self-registration` enabled: users can register via `/register`
  - disabled: all users must be created by an admin in the UI

### Generate JWT Key Pair

```bash
openssl genrsa -out private.pem 2048
openssl rsa -in private.pem -pubout -out public.pem
# Add contents to .env as JWT_PRIVATE_KEY and JWT_PUBLIC_KEY
```

### Production Deployment

```bash
# Deploy with a specific image SHA
bash infrastructure/scripts/deploy.sh <git-sha>
```

### Signed Android Release

Create the TimeLeaf release key once and keep an encrypted backup. Every update for
the same Android application ID must use this exact key.

```bash
keytool -genkeypair -v \
  -keystore android/app/timeleaf-release.jks \
  -alias timeleaf \
  -keyalg RSA -keysize 4096 -validity 10000
cp android/key.properties.example android/key.properties
android/gradlew -p android :app:assembleRelease
```

Set the real passwords in the ignored `android/key.properties`, then verify the APK:

```bash
"$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -n 1)" \
  verify --verbose --print-certs android/app/build/outputs/apk/release/app-release.apk
```

For GitHub releases, store the base64-encoded keystore in the
`PLAY_STORE_UPLOAD_KEY` secret and configure `KEYSTORE_KEY_ALIAS`,
`KEYSTORE_STORE_PASSWORD`, and `KEYSTORE_KEY_PASSWORD` with the same values.

## Features

- **Shared Calendars** — Create and share calendars with family members
- **Recurring Events** — Full RFC5545 RRULE support (daily/weekly/monthly/yearly, BYDAY, UNTIL, COUNT, EXDATE)
- **Task Management** — Assign tasks with priorities and due dates
- **Conflict Resolution** — Optimistic locking with visible conflict dialog when two users edit simultaneously
- **Realtime Updates** — SSE push with polling fallback
- **Offline Android** — Room DB caching, WorkManager sync, offline mutation queue
- **Self-Hosted Push** — ntfy.sh notifications without Google Play Services
- **Role-Based Access** — Owner and member roles per calendar

## API

Base URL: `/api/v1`

All responses use the envelope:

```json
{ "data": {}, "error": null }
```

See the [concept document](ai-development/concepts/timeleaf-concept.md) for the full API contract.

## Security

- Argon2id password hashing (memoryCost=65536, timeCost=3)
- RS256 JWT access tokens (15 min) + rotating refresh tokens (30 days)
- Refresh token stored as SHA-256 hash only
- httpOnly/Secure/SameSite=Strict cookies for refresh tokens
- Replay attack detection — reused tokens revoke entire family
- Rate limiting on auth routes (5 req/15 min for login/register)
- Parameterized SQL queries throughout
