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

## Event Times

Timed appointments are stored and exchanged as UTC instants (`Z`), without a
per-event timezone. Editors interpret input in the selected display timezone;
calendar views and event details convert the stored instant to that timezone.
Android uses the profile timezone unless "Use device timezone" is enabled.

All-day appointments are calendar-date ranges, not zoned times. The API encodes
them as UTC midnight date markers with an exclusive end date: October 18 alone
is `2026-10-18T00:00:00Z` through `2026-10-19T00:00:00Z`. Clients display those
dates unchanged in every timezone. Personal reminders use the fixed event date
and the recipient's local reminder time. Recurrence expansion uses the same UTC
basis on the server and Android.

Existing all-day records saved using local midnight are not automatically
rewritten: their originally intended dates cannot always be recovered without
knowing the original input timezone. Correct those dates explicitly when editing.
Deploy the updated backend and clients together for the all-day convention.

## Calendar Reminders

Web calendar settings and Android calendar details offer default event reminders:
days before the occasion, a local time for all-day events, and an optional hourly,
daily or weekly repeat until confirmed. Calendar owners manage these defaults;
each member must enable reminders personally. Existing and new events inherit the
defaults. Personal event settings can inherit, disable or override them.

Reminders do not require event participation. An explicit empty `participant_ids`
array creates an event without participants; omitting the field retains the
existing automatic calendar-owner participation.

The notification center offers **Confirm** and **Remind me later** (one hour,
one day or one week). Read status is independent from confirmation. Confirmation
applies only to the current user and occurrence, not the next annual occasion.
Snoozing changes the next delivery; subsequent deliveries use the configured
repeat interval. Repeats continue after the occasion until confirmed. Deleted or
cancelled events and revoked calendar access stop delivery.

All-day reminders use calendar days and the personal timezone, including daylight
saving changes. Timed events use their start time minus the configured number of
days. Enabling reminders late catches upcoming occasions without replaying old
occasions. Confirmation and snoozing require a server connection; unsuccessful
requests remain actionable rather than being marked complete locally.

State is stored on the server. Web uses SSE with a 30-second inbox refresh;
Android refreshes the open notification center every 30 seconds and on manual
refresh. Push uses the existing registered ntfy/UnifiedPush endpoints, with the
in-app inbox available even without push registration.

The additive schema is applied by backend startup from
`infrastructure/postgres/init.sql`; restart or redeploy the backend before using
updated clients. No database reset is required.

## Participants and Task Assignees

Web and Android use individual people selections for event participants and task
assignees. Only the selected calendar's owner and accepted members are eligible;
group calendars use accepted group members, including managed profiles without
logins. Pending invitations are excluded. **Add all current group members** (or
**Add all calendar members** for a personal calendar) selects a snapshot that can
be adjusted individually. Later joiners are not automatically assigned.

Calendar settings independently default new event attendees and task assignees to
the creator, all eligible people, or nobody. These defaults preselect individual
people and do not overwrite manual selections or existing items. A creator who
is not an eligible member is not selected. Explicit empty selections stay empty.

Changing a task's calendar keeps eligible selections and removes others with a
notice. Departed members remain on existing tasks until the next editor load;
the server validates current membership on save. Android preserves selections
when the roster is unavailable and disables selection controls. Rejected offline
task changes remain queued and show a correction message rather than being
silently marked synced.

## Android Month Widget

The Android month home-screen widget shows only the four, five, or six weeks
needed for the month. Compact week rows leave more room for the selected day's
agenda. Selected people and calendars appear at the top left; tap their names to
configure the widget. Entry counts remain in the selected-day agenda header.
Previously synchronized Room data remains visible when it matches the widget's
saved filters. The widget shows a verified sync time when available and marks
the view offline after three consecutive widget connection failures or 15 seconds
without validated internet, clearing it when the API responds. Android may delay
the offline update when the app is in the background.
Unknown sync times are omitted, and sync errors remain distinct from offline status.
Server-side permission changes are learned after reconnecting; a projection
rejected by an authorization check is not restored from the Room fallback.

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

The VS Code dev container automatically starts PostgreSQL and ntfy, connects to
their Compose network, and normalizes local database URLs to `postgres:5432` on
each start. Credentials and remote database URLs are preserved. If you create
`infrastructure/.env` after opening the dev container, rerun its setup:

```bash
node .devcontainer/start-services.cjs
```

The local backend stores attachments in the workspace `data/attachments`
directory configured by `ATTACHMENTS_DIR` in the environment template. This
directory persists across backend restarts and is ignored by Git. The Compose
backend service keeps its separate `/var/lib/timeleaf/attachments` path and
named volume. If you already have `infrastructure/.env`, update its
`ATTACHMENTS_DIR` explicitly; configured paths are never changed or migrated
automatically. Preserve any existing attachment files before changing their
storage root.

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

### Android Gradle Task Discovery

Native library stripping requires the Android NDK. Install the NDK version
selected by the Android Gradle plugin (currently `28.2.13676358`) using Android
Studio's SDK Manager or `sdkmanager "ndk;28.2.13676358"`. If stripping still
fails, run the build with `--info` to see which ABI or strip tool is missing.

```bash
cd android
./gradlew :app:tasks --all --console=plain
```

Release host unit tests are explicitly enabled because Compose Preview needs
their resource APK when Gradle discovers preview tasks, including during VS Code
project import. Task discovery does not require release signing credentials.

Android session preferences are encrypted with an Android Keystore key. Existing
encrypted and legacy session preferences are migrated on first access, then
removed after the new data is saved. If secure storage is unavailable, TimeLeaf
does not fall back to plaintext or delete the saved session. Session files are
excluded from device and cloud backups because Keystore keys are not transferable;
sign in again after restoring or transferring the app.
When testing an upgrade on a device, confirm the existing session and settings
survive the update and an app restart, then check token refresh and sign-out.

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
- **Recurring Tasks**: Web and Android support daily, weekly, monthly and yearly
  rules with intervals and end conditions. Completing a task keeps its history
  and immediately creates the next future occurrence on the original schedule;
  missed dates are skipped and copied subtasks start unchecked. Changes can apply
  to one occurrence, this and future occurrences, or the entire series.
- **Conflict Resolution** — Optimistic locking with visible conflict dialog when two users edit simultaneously
- **Realtime Updates** — SSE push with polling fallback
- **Offline Android** — Room DB caching, WorkManager sync, offline mutation queue
- **Self-Hosted Push** — ntfy.sh notifications without Google Play Services
- **People and Groups** — Independent profiles, private groups, managed profiles without logins, and later account activation
- **Scoped Privacy** — Per-person and per-event visibility, separate organizer/editor/manager rights, and private notes
- **Personal Views** — Select people, show shared events once, and filter by any or all selected participants

## Calendar and Permission Model

An account authenticates a person; it is not the person itself. A profile can exist
without a login. Activating it preserves its ID, group memberships, calendars and
participation. Existing explicit profile managers retain their management rights.
For authenticated profiles, person IDs equal account IDs. The legacy attendee
field `user_id` now references a person and can therefore identify a profile
without a login.

A person can join multiple private groups. Group members do not gain access to
other groups or private personal appointments. Group invitations require
acceptance, except when a profile manager adds a person they manage. Groups have
`admin` and `member` roles; the last accepted admin cannot be removed or demoted.
Instance administration, group administration, person management and event editing
are separate capabilities. An instance admin has no automatic event-reading grant.
As with any self-hosted system, infrastructure/database operators can access the
underlying data; these rules are application-level authorization, not encryption
against the host operator.

Each calendar belongs to exactly one person (`owner_id`) or group (`group_id`).
Group-calendar membership is derived from accepted group membership. Direct
calendar invitations remain available for personal calendars. Calendar ownership
and group management are not automatic editing grants for other organizers'
group events.

An event exists once in exactly one calendar. Participation is a relation to
people, not a copied event in each calendar. Group membership alone does not
create participation. Adding all current members snapshots that membership at
creation time; later joiners are not added retroactively. Personal-calendar owners
are automatically included. Other invitees start as pending and may accept,
tentatively accept, or decline. Declined invitations remain accessible to the
invitee but are excluded from the ordinary person-based view. Profile managers
can answer for managed people.
Managing an invitee inherits only that invitee's allowed event disclosure and
does not grant editing rights to the shared event or access to the full roster.

### Disclosure and Editing

| Visibility | Disclosed information                                    |
| ---------- | -------------------------------------------------------- |
| `none`     | No event                                                 |
| `busy`     | Occupied time without title or details                   |
| `title`    | Title and occupied time, no description, location or URL |
| `full`     | Full event details                                       |

Calendar defaults apply only within that calendar's accepted membership context.
Personal shares grant visibility to one recipient across that person's active
participation. Ordinary grants combine using their highest visibility. An explicit
event exception both grants its specified visibility and caps ordinary grants at
that level. `null` restores inherited grants. Invitees always retain at least
title and time; explicit organizers, editors and profile managers retain the
details necessary to manage the event. Only the organizer or an applicable profile
manager can change event permissions. Private notes are always scoped to their
author, even when someone else manages the event.

The participant list requires a separate event setting. It does not reveal other
groups or unknown profiles. Person filters cannot be used to infer hidden
participant associations: those require personal sharing, management rights, own
participation, or an appropriately visible participant list. Missing events never
imply that a person is free. Search, attachments, discussions, sync and notification
delivery enforce the same event disclosure policy. SSE sends invalidations rather
than unfiltered event/discussion content.

### New API Surfaces

| Endpoint                                                             | Purpose                                              |
| -------------------------------------------------------------------- | ---------------------------------------------------- |
| `GET/POST /people`                                                   | Discover authorized people; create a managed profile |
| `GET/PUT /people/:id/shares`                                         | Read/update recipient-specific personal visibility   |
| `POST /people/:id/managers`                                          | Explicitly grant profile management                  |
| `POST /people/:id/activate`                                          | Create a login for the same managed identity         |
| `GET/POST /groups`                                                   | List memberships/invitations; create a group         |
| `GET/POST /groups/:id/members`                                       | List members; invite or add a managed profile        |
| `PATCH /groups/:id/invitation`                                       | Accept or decline a group invitation                 |
| `PATCH/DELETE /groups/:id/members/:memberId`                         | Change role, remove a member or leave                |
| `GET /events/people?person_ids=...&start=...&end=...&match=any\|all` | Deduplicated, authorized personal view               |
| `GET/PUT /events/:id/permissions`                                    | Organizer-controlled recipient exceptions/editors    |
| `PATCH /events/:id/attendees/:personId`                              | Own or delegated participation response              |
| `PUT /events/:id/private-note`                                       | Update the caller's private note                     |

Paths above are relative to `/api/v1`. Create-event requests accept
`participant_ids`; responses expose `visibility` and
`can_edit` and `can_manage_permissions`. General instance-wide user search is not a member directory: partial
matches are limited to known people; exact usernames can be used for invitations.

### Development Database Reset

This development architecture intentionally does not migrate the old calendar
database. Stop the backend, clear the development database's `public` schema,
then restart it. This destroys existing application data:

```sql
DROP SCHEMA public CASCADE;
CREATE SCHEMA public;
```

The canonical baseline is `infrastructure/postgres/init.sql`, executed by backend
startup and integration tests. Historical files under `src/db/migrations` are not
the bootstrap source. Android Room version 7 rebuilt earlier local caches;
version 8 added offline participant IDs, and version 9 removes the obsolete
roster-visibility flag while preserving local events and participant IDs.
Sync requests with `event_snapshot=true` return an authoritative
visible event set, so Android can remove revoked records and replace redacted
details, including previously dirty server-synced records. Unsynced local creates
are preserved. Already downloaded information cannot be revoked while a device is
offline.

### Verification

```bash
pnpm --filter @timeleaf/backend test
pnpm --filter @timeleaf/backend lint
pnpm --filter @timeleaf/web exec eslint src
pnpm --filter @timeleaf/web build
pnpm exec playwright test tests/e2e/people-calendar.spec.ts
pnpm exec playwright test tests/e2e/calendar-assignments.spec.ts
android/gradlew -p android :app:testDebugUnitTest
```

The focused browser suite covers desktop and mobile profile activation, group
calendars, deduplication, delegated attendance and private participant views. It
requires running development servers, Chromium (`pnpm exec playwright install
--with-deps chromium`) and either an empty database or enabled self-registration.
Integration tests reset the configured database; never point tests at production.

### Android and Backend Compatibility

The Android app and backend must both include the people/group architecture.
A 404 on `/api/v1/people`, `/api/v1/groups` or `/api/v1/events/people` indicates
an older backend or the wrong configured server address, not a missing Android
screen. Starting a local dev server does not update an already-running Docker
backend on the host's published port. Rebuild that backend without touching the
database or its volumes:

```bash
docker compose -f infrastructure/docker-compose.yml up -d --build --no-deps backend
```

This assumes the database already uses the current baseline; do not reset a
populated database just to replace an outdated backend image. An unauthenticated
request to the new routes should return 401 rather than 404.

Android surfaces an explicit compatibility message for these missing routes and
rejects legacy sync responses without the authoritative snapshot flag. Gson does
not apply Kotlin constructor defaults to omitted JSON fields: missing/null event
visibility is treated as read-only occupied time, never as a grant to read details
or edit. Event creation, refresh, SSE and detail loading share the same mapper.

Native controls cover managed profiles and activation, group invitations and
roles, personal shares, person filters, event participants, delegated attendance,
private notes and organizer-controlled permissions. Personal calendar invitations
use usernames. Group-calendar membership is managed through group endpoints.
The event editor can add all currently accepted group members; the selected IDs
are retained for offline replay. Replacing the APK preserves existing version 7
offline records. No connected Android device is required for the unit suite, but
on-device interaction and installation require an available emulator/device.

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
