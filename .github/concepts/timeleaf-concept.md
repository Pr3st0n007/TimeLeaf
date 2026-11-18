# TimeLeaf — Vollständiges Konzeptdokument

> Erstellt: 2026-04-27  
> Status: Bereit für Implementation Agent  
> Basis: TimeTree Feature-Parity-Analyse + Bestandsaufnahme des existierenden Codes

---

## Inhaltsverzeichnis

1. [Projektziel & Scope](#1-projektziel--scope)
2. [A — Architekturentscheidungen (ADRs)](#a--architekturentscheidungen-adrs)
3. [B — Datenmodell (vollständig)](#b--datenmodell-vollständig)
4. [C — API-Design (alle Endpunkte)](#c--api-design-alle-endpunkte)
5. [D — Implementierungsplan](#d--implementierungsplan)
6. [E — Projektstruktur](#e--projektstruktur)
7. [F — Teststrategie](#f--teststrategie)
8. [G — Betriebsstrategie](#g--betriebsstrategie)
9. [Feature-Status-Matrix](#feature-status-matrix)

---

## 1. Projektziel & Scope

TimeLeaf ist eine **selbst-hostbare, datenschutzfreundliche Alternative zu TimeTree** für Familien und kleine Teams. Die App ermöglicht das gemeinsame Verwalten von Kalendern, Terminen und Aufgaben — ohne Cloud-Abhängigkeit.

### Kern-Prinzipien

| Prinzip                     | Konsequenz                                                |
| --------------------------- | --------------------------------------------------------- |
| Self-hosted first           | Docker Compose + Caddy, kein Kubernetes, kein SaaS        |
| Datenschutz                 | Keine externen Tracking-Dienste, alle Daten on-premise    |
| Feature-Parity mit TimeTree | Alle kostenlosen TimeTree-Features sind Pflicht           |
| Offline-fähig (Android)     | Room DB + Mutation Queue + Sync bei Reconnect             |
| Eine Sprache (TypeScript)   | Backend, Frontend und Shared-Package teilen Typen/Schemas |

### Was explizit OUT OF SCOPE ist

- Dateianhänge / Foto-Albums (Premium-Feature bei TimeTree, S3-Abhängigkeit)
- Öffentliche Kalender (Public Calendar)
- Drittanbieter-Kalender-Sync (Google Calendar, iCal-Import)
- Sticker / animierte Elemente
- Werbung / Premium-Tier

---

## A — Architekturentscheidungen (ADRs)

### ADR-001: Backend — Fastify (Node.js / TypeScript)

**Status**: Accepted (bereits implementiert)

**Context**  
Das Backend muss REST-APIs, JWT-Auth, SSE-Streaming und PostgreSQL-Zugriff bereitstellen. Als Solo-Entwickler ist ein einziges Ökosystem (TypeScript) bevorzugt, um Typen zwischen Backend, Frontend und Shared-Package zu teilen.

**Decision**  
Fastify mit TypeScript. PostgreSQL-Zugriff über raw `pg` (keine ORM-Schicht).

**Reasoning**

- TypeScript in Backend + Frontend + Shared = Typen werden einmal in `packages/shared` definiert und überall wiederverwendet
- Fastify ist deutlich schneller als Express und hat eingebautes Schema-Validation-System
- Kein ORM reduziert Komplexität; SQL ist für diesen Scope besser lesbar und debuggbar
- `pg` hat exzellente PostgreSQL-Unterstützung (RETURNING, CTE, Arrays, JSONB)

**Alternativen**

| Option          | Pro                                      | Kontra                                                    |
| --------------- | ---------------------------------------- | --------------------------------------------------------- |
| Go (Fiber/Chi)  | Kleinstes Docker-Image, hohe Performance | Kein TypeScript-Sharing, zwei Sprachen im Monorepo        |
| Express         | Bekannt, riesiges Ökosystem              | Langsamer, weniger strukturiert, kein built-in Validation |
| Prisma + NestJS | Gute DX, Auto-Migrations                 | Sehr schwer, Prisma-Client-Size, Over-Engineering für MVP |

**Consequences**  
SQL-Migrations müssen manuell geschrieben werden. Kein Auto-Schema-Generation. Dafür: vollständige Kontrolle über Queries, keine N+1-Probleme durch ORM-Magic.

---

### ADR-002: Frontend — Next.js 15 (App Router / TypeScript)

**Status**: Accepted (bereits implementiert)

**Context**  
Die Web-App ist primäre Benutzeroberfläche. SSR ermöglicht schnelle First-Paint und vereinfacht Auth-Handling (httpOnly-Cookies). TanStack Query übernimmt Client-Side-Caching.

**Decision**  
Next.js 15 (App Router) mit TypeScript. Tailwind CSS für Styling. FullCalendar für Kalenderansichten. TanStack Query für Server-State.

**Reasoning**

- App Router ermöglicht Server Components → weniger Client-Side JavaScript
- `next/image` und `next/font` für performante Assets out-of-the-box
- FullCalendar ist die ausgereifteste Open-Source-Kalenderkomponente für React
- TanStack Query minimiert unnötige Refetches und bietet optimistische Updates

**Alternativen**

| Option           | Pro                      | Kontra                                                         |
| ---------------- | ------------------------ | -------------------------------------------------------------- |
| SvelteKit        | Kleinere Bundle, gute DX | Kein React-Ökosystem, FullCalendar nur React-native            |
| Vite + React SPA | Einfacher                | Kein SSR, keine Server Components, schlechtere SEO/Performance |
| Remix            | Gutes Data-Loading       | Weniger verbreitet, kleineres Ökosystem                        |

---

### ADR-003: Android — Kotlin + Jetpack Compose

**Status**: Accepted (bereits implementiert)

**Context**  
Die Android-App muss offline-first sein: Termine erstellen ohne Netzwerk, bei Reconnect synchronisieren. Push-Benachrichtigungen (ntfy / UnifiedPush) für Reminder.

**Decision**  
Kotlin + Jetpack Compose. Room für lokale DB. WorkManager für Hintergrund-Sync. Retrofit für API-Calls.

**Reasoning**

- Native Android = beste Performance, tiefste Integration mit OS-Benachrichtigungen
- Room + WorkManager ist die Standard-Lösung für offline-first auf Android
- Kein JS-Bridge-Overhead (React Native), kein Dart (Flutter)
- Jetpack Compose ist die Zukunft der Android-Entwicklung

---

### ADR-004: Authentifizierung — JWT + Refresh-Token-Rotation

**Status**: Accepted (bereits implementiert)

**Context**  
Selbst-gehostet, stateless API. Kein Session-Store (Redis) gewünscht.

**Decision**  
Access Token (JWT, RS256, 15 Min.) + Refresh Token (opaque, SHA-256-gehashed in DB, 30 Tage). Rotation: altes Refresh Token wird bei jeder Nutzung invalidiert.

**Reasoning**

- Stateless: kein Session-Store notwendig → einfachere Infrastruktur
- Refresh-Token-Rotation verhindert Token-Replay-Angriffe
- httpOnly-Cookie für Refresh Token verhindert XSS-Zugriff
- Access Token im Memory (Zustandsspeicher im Browser), nie in localStorage

---

### ADR-005: Datenbank — PostgreSQL 16

**Status**: Accepted (bereits implementiert)

**Reasoning**

- Vollständige ACID-Kompatibilität für Konfliktauflösung (optimistic locking via `version`-Spalte)
- `TIMESTAMPTZ` für korrekte Zeitzonen-Behandlung
- `JSONB` für flexible Payloads (Notifications)
- `gen_random_uuid()` via `pgcrypto`
- Bewährte Backup/Restore-Tooling (`pg_dump`)

---

### ADR-006: Echtzeit-Sync — SSE (Server-Sent Events)

**Status**: Accepted (bereits implementiert)

**Context**  
Kalender-Mitglieder sollen Änderungen anderer Nutzer in Echtzeit sehen (neue Events, Updates, Kommentare).

**Decision**  
SSE (`/api/v1/sync/events`) statt WebSockets.

**Reasoning**

- SSE ist unidirektional (Server → Client) → ausreichend für diesen Use Case
- Kein WebSocket-Upgrade-Handshake notwendig
- Funktioniert problemlos hinter Caddy-Reverse-Proxy ohne spezielle Config
- Reconnect-Logic ist im Browser nativ eingebaut

---

### ADR-007: Self-Hosting — Docker Compose + Caddy

**Status**: Accepted (bereits implementiert)

**Reasoning**

- Docker Compose reicht für 1–20 Benutzer vollständig aus
- Caddy: automatisches HTTPS, einfaches Caddyfile, kein Zertifikat-Management-Overhead
- Tailscale-Hostname für sicheren Zugriff ohne Port-Öffnung im Router
- Kein Kubernetes, kein Terraform — maximale Einfachheit

---

## B — Datenmodell (vollständig)

### Übersicht aller Tabellen

```
users
calendars
calendar_members
events
event_reminders          ← neu/vorhanden
event_attendees
event_comments           ← FEHLT
tasks
task_checklists          ← FEHLT
memos                    ← FEHLT
activity_log             ← FEHLT
notifications
refresh_tokens
```

### Vollständiges Schema

```sql
-- ============================================================
-- EXTENSIONS
-- ============================================================
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ============================================================
-- USERS
-- ============================================================
CREATE TABLE IF NOT EXISTS users (
  id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  email         VARCHAR(255) NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  display_name  VARCHAR(120) NOT NULL,
  avatar_url    TEXT,
  timezone      VARCHAR(64) NOT NULL DEFAULT 'UTC',
  default_event_calendar_id UUID,
  default_task_calendar_id  UUID,
  default_memo_calendar_id  UUID,
  last_seen_at  TIMESTAMPTZ,                                  -- NEW: "zuletzt online"
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ============================================================
-- CALENDARS
-- ============================================================
CREATE TABLE IF NOT EXISTS calendars (
  id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  owner_id     UUID NOT NULL REFERENCES users(id),
  name         VARCHAR(120) NOT NULL,
  color        VARCHAR(16) NOT NULL DEFAULT '#2E6F40',
  description  TEXT,
  cover_image  TEXT,                                          -- NEW: Titelbild-URL
  personal_user_id UUID UNIQUE REFERENCES users(id) ON DELETE CASCADE,
  is_default   BOOLEAN NOT NULL DEFAULT FALSE,                -- legacy marker; not a per-user creation preference
  sort_order   INTEGER NOT NULL DEFAULT 0,                   -- NEW: Kalender sortieren
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at   TIMESTAMPTZ
);

-- ============================================================
-- CALENDAR_MEMBERS
-- ============================================================
CREATE TABLE IF NOT EXISTS calendar_members (
  id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id  UUID NOT NULL REFERENCES calendars(id),
  user_id      UUID NOT NULL REFERENCES users(id),
  role         VARCHAR(16) NOT NULL CHECK (role IN ('owner', 'member')),
  invited_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  accepted_at  TIMESTAMPTZ,
  notify_muted BOOLEAN NOT NULL DEFAULT FALSE,               -- NEW: Benachrichtigungen stummschalten
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (calendar_id, user_id)
);

-- Default calendars are per-user and per-object-type. All three point to an
-- accessible calendar; new users initially point all of them at their personal
-- calendar. After calendars exists, add FKs with ON DELETE SET NULL.
ALTER TABLE users ADD CONSTRAINT users_default_event_calendar_fk
  FOREIGN KEY (default_event_calendar_id) REFERENCES calendars(id) ON DELETE SET NULL;
ALTER TABLE users ADD CONSTRAINT users_default_task_calendar_fk
  FOREIGN KEY (default_task_calendar_id) REFERENCES calendars(id) ON DELETE SET NULL;
ALTER TABLE users ADD CONSTRAINT users_default_memo_calendar_fk
  FOREIGN KEY (default_memo_calendar_id) REFERENCES calendars(id) ON DELETE SET NULL;

CREATE TABLE IF NOT EXISTS calendar_access_revocations (
  calendar_id UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  revoked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (calendar_id, user_id)
);

-- Every account gets one personal calendar named from display_name and the
-- account language. Its name is not automatically changed if the profile name
-- or language changes. It is shareable, but cannot be deleted or transferred.
-- Account deletion deletes this calendar and its contents.
-- New events, tasks, and memos use their respective defaults unless the user
-- chooses another accessible calendar during creation. All three object types
-- must always belong to a calendar.
-- Removing a member revokes access without deleting event attendees, task
-- assignments, authorship, comments, or other historical references. Defaults
-- pointing at the removed calendar fall back to the personal calendar;
-- pending reminders and content-bearing notifications are canceled. Accepting
-- a later invitation restores access without rewriting history.

-- ============================================================
-- EVENTS
-- ============================================================
CREATE TABLE IF NOT EXISTS events (
  id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id       UUID NOT NULL REFERENCES calendars(id),
  created_by        UUID NOT NULL REFERENCES users(id),
  title             VARCHAR(200) NOT NULL,
  description       TEXT,
  start_at          TIMESTAMPTZ NOT NULL,
  end_at            TIMESTAMPTZ NOT NULL,
  all_day           BOOLEAN NOT NULL DEFAULT FALSE,
  location          TEXT,
  label_color       VARCHAR(16),                             -- per-Event-Farbe (Hex)
  url               TEXT,                                    -- Web-Link
  recurrence_rule   TEXT,                                    -- RRULE-String
  recurrence_until  TIMESTAMPTZ,
  parent_event_id   UUID REFERENCES events(id),             -- Ausnahme einer Wiederholung
  recurrence_series_id UUID,                                -- stabile Serienlinie über Splits
  occurrence_start  TIMESTAMPTZ,                            -- unveränderbarer ursprünglicher Slot
  is_pinned         BOOLEAN NOT NULL DEFAULT FALSE,          -- NEW: Event anheften
  status            VARCHAR(16) NOT NULL DEFAULT 'confirmed'
                      CHECK (status IN ('confirmed', 'tentative', 'cancelled')),
  version           INTEGER NOT NULL DEFAULT 1,
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at        TIMESTAMPTZ,
  CHECK (end_at > start_at)
);

-- Volltext-Suche Index
CREATE INDEX IF NOT EXISTS idx_events_title_fts
  ON events USING gin(to_tsvector('simple', title));
CREATE INDEX IF NOT EXISTS idx_events_calendar_id ON events(calendar_id);
CREATE INDEX IF NOT EXISTS idx_events_start_at    ON events(start_at);
CREATE INDEX IF NOT EXISTS idx_events_deleted_at  ON events(deleted_at) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_events_pinned      ON events(calendar_id, is_pinned) WHERE is_pinned = TRUE;

-- ============================================================
-- EVENT_REMINDERS
-- ============================================================
CREATE TABLE IF NOT EXISTS event_reminders (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id    UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  offset_min  INTEGER NOT NULL CHECK (offset_min >= 0),      -- Minuten vor Event-Start
  sent_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (event_id, user_id, offset_min)
);

CREATE INDEX IF NOT EXISTS idx_event_reminders_unsent
  ON event_reminders(sent_at) WHERE sent_at IS NULL;

-- ============================================================
-- EVENT_ATTENDEES
-- ============================================================
CREATE TABLE IF NOT EXISTS event_attendees (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id        UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  response_status VARCHAR(16) NOT NULL DEFAULT 'pending'
                    CHECK (response_status IN ('accepted', 'declined', 'tentative', 'pending')),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (event_id, user_id)
);

-- ============================================================
-- EVENT_COMMENTS  (NEU)
-- ============================================================
CREATE TABLE IF NOT EXISTS event_comments (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id    UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body        TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 2000),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_event_comments_event_id
  ON event_comments(event_id) WHERE deleted_at IS NULL;

-- ============================================================
-- TASKS
-- ============================================================
CREATE TABLE IF NOT EXISTS tasks (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id     UUID NOT NULL REFERENCES calendars(id),
  created_by      UUID NOT NULL REFERENCES users(id),
  assigned_to     UUID REFERENCES users(id),
  title           VARCHAR(200) NOT NULL,
  description     TEXT,
  priority        VARCHAR(16) NOT NULL DEFAULT 'medium'
                    CHECK (priority IN ('low', 'medium', 'high', 'urgent')),
  due_date        DATE,
  due_time        TIME,
  status          VARCHAR(20) NOT NULL DEFAULT 'open'
                    CHECK (status IN ('open', 'in_progress', 'done', 'cancelled')),
  linked_event_id UUID REFERENCES events(id),
  version         INTEGER NOT NULL DEFAULT 1,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_tasks_calendar_id ON tasks(calendar_id);
CREATE INDEX IF NOT EXISTS idx_tasks_assigned_to ON tasks(assigned_to);
CREATE INDEX IF NOT EXISTS idx_tasks_deleted_at  ON tasks(deleted_at) WHERE deleted_at IS NULL;

-- ============================================================
-- TASK_CHECKLISTS  (NEU)
-- ============================================================
CREATE TABLE IF NOT EXISTS task_checklists (
  id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  task_id     UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
  title       VARCHAR(200) NOT NULL,
  is_checked  BOOLEAN NOT NULL DEFAULT FALSE,
  sort_order  INTEGER NOT NULL DEFAULT 0,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_task_checklists_task_id ON task_checklists(task_id);

-- ============================================================
-- MEMOS  (NEU — datumlose Notizen pro Kalender)
-- ============================================================
CREATE TABLE IF NOT EXISTS memos (
  id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id  UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  created_by   UUID NOT NULL REFERENCES users(id),
  body         TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 4000),
  sort_order   INTEGER NOT NULL DEFAULT 0,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at   TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_memos_calendar_id
  ON memos(calendar_id) WHERE deleted_at IS NULL;

-- ============================================================
-- ACTIVITY_LOG  (NEU — Aktivitäts-Feed pro Kalender)
-- ============================================================
CREATE TABLE IF NOT EXISTS activity_log (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id     UUID NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  actor_id        UUID NOT NULL REFERENCES users(id),
  action          VARCHAR(48) NOT NULL,
    -- 'event.created' | 'event.updated' | 'event.deleted'
    -- 'task.created' | 'task.completed' | 'task.deleted'
    -- 'memo.created' | 'memo.updated' | 'memo.deleted'
    -- 'member.joined' | 'member.left' | 'member.removed'
    -- 'comment.posted'
  reference_type  VARCHAR(16) NOT NULL,  -- 'event' | 'task' | 'memo' | 'member' | 'comment'
  reference_id    UUID NOT NULL,
  reference_title VARCHAR(200),          -- denormalisiert für Anzeige
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_activity_log_calendar_created
  ON activity_log(calendar_id, created_at DESC);

-- ============================================================
-- NOTIFICATIONS
-- ============================================================
CREATE TABLE IF NOT EXISTS notifications (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         UUID NOT NULL REFERENCES users(id),
  reference_type  VARCHAR(16) NOT NULL CHECK (reference_type IN ('event', 'task', 'comment', 'invite')),
  reference_id    UUID NOT NULL,
  type            VARCHAR(16) NOT NULL CHECK (type IN ('reminder', 'invite', 'update', 'comment')),
  channel         VARCHAR(16) NOT NULL CHECK (channel IN ('push', 'browser', 'email')),
  payload         JSONB NOT NULL DEFAULT '{}'::jsonb,
  trigger_at      TIMESTAMPTZ NOT NULL,
  sent_at         TIMESTAMPTZ,
  read_at         TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_notifications_user_id ON notifications(user_id);
CREATE INDEX IF NOT EXISTS idx_notifications_pending
  ON notifications(trigger_at) WHERE sent_at IS NULL;

-- ============================================================
-- REFRESH_TOKENS
-- ============================================================
CREATE TABLE IF NOT EXISTS refresh_tokens (
  id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id              UUID NOT NULL REFERENCES users(id),
  token_hash           TEXT NOT NULL UNIQUE,
  issued_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at           TIMESTAMPTZ NOT NULL,
  revoked_at           TIMESTAMPTZ,
  user_agent           TEXT,
  ip_addr              INET,
  replaced_by_token_id UUID REFERENCES refresh_tokens(id),
  created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_hash ON refresh_tokens(token_hash);
```

### ER-Diagramm (vereinfacht)

```
users ─────────────────────────────────────────────────────────┐
  │                                                            │
  ├── owns ──► calendars ◄── calendar_members ──── users      │
  │                │                                           │
  │                ├── events ◄── event_reminders ─── users   │
  │                │         ◄── event_attendees ─── users    │
  │                │         ◄── event_comments ──── users    │
  │                │                                           │
  │                ├── tasks ◄── task_checklists               │
  │                │                                           │
  │                ├── memos                                   │
  │                │                                           │
  │                └── activity_log ◄──────────────────────────┘
  │
  └── notifications
  └── refresh_tokens
```

---

## C — API-Design (alle Endpunkte)

### Basis-Format

Alle Responses folgen dem Envelope-Pattern:

```json
// Erfolg
{ "data": <payload>, "error": null }

// Fehler
{ "data": null, "error": { "code": "ERROR_CODE", "message": "...", "details": {} } }
```

### Auth-Flow

```
POST /api/v1/auth/register   → 201 { user, access_token } + Set-Cookie: refresh_token (httpOnly)
POST /api/v1/auth/login      → 200 { user, access_token } + Set-Cookie: refresh_token (httpOnly)
POST /api/v1/auth/refresh    → 200 { access_token }       + neues Set-Cookie (Token-Rotation)
POST /api/v1/auth/logout     → 204                        + Cookie löschen, Token invalidieren
```

### Endpunkte — Übersicht

#### Auth (`/api/v1/auth/...`)

| Method | Path             | Beschreibung             | Auth   |
| ------ | ---------------- | ------------------------ | ------ |
| POST   | `/auth/register` | Neuen Account erstellen  | Nein   |
| POST   | `/auth/login`    | Login, Tokens ausstellen | Nein   |
| POST   | `/auth/refresh`  | Access Token erneuern    | Cookie |
| POST   | `/auth/logout`   | Tokens invalidieren      | JWT    |

#### Users (`/api/v1/users/...`)

| Method | Path        | Beschreibung                               | Auth |
| ------ | ----------- | ------------------------------------------ | ---- |
| GET    | `/users/me` | Eigenes Profil                             | JWT  |
| PATCH  | `/users/me` | Profil bearbeiten (Name, Zeitzone, Präferenzen) | JWT  |
| PUT    | `/users/me/avatar` | Eigenes Konto-Profilbild als JPEG (max. 512 px / 1 MiB) hochladen oder ersetzen | JWT |
| GET    | `/users/:userId/avatar` | Geschütztes Konto-Profilbild abrufen; eigenes Bild oder für den Aufrufer sichtbare Personen | JWT |
| DELETE | `/users/me` | Account löschen (soft)                     | JWT  |

`PUT /users/me/avatar` accepts one multipart `file` part with `Content-Type: image/jpeg`.
The server validates the JPEG frame dimensions and size, stores the bytes on the authenticated
account, and returns a versioned relative `avatar_url` protected by the Bearer-authenticated
GET route. Retrieval is allowed for the account owner or an account whose person profile is
visible through the existing people-sharing rules; otherwise the route returns 404. Avatar
URLs contain no credentials and are not anonymously accessible. Replacement is atomic, so an
invalid or failed upload leaves the previous image and URL unchanged.

#### Calendars (`/api/v1/calendars/...`)

| Method | Path                             | Beschreibung                     | Auth               |
| ------ | -------------------------------- | -------------------------------- | ------------------ |
| GET    | `/calendars`                     | Alle zugänglichen Kalender       | JWT                |
| POST   | `/calendars`                     | Neuen Kalender erstellen         | JWT                |
| GET    | `/calendars/:id`                 | Kalender-Details                 | JWT + Member       |
| PATCH  | `/calendars/:id`                 | Name/Farbe/Cover bearbeiten      | JWT + Owner        |
| DELETE | `/calendars/:id`                 | Kalender löschen                 | JWT + Owner        |
| GET    | `/calendars/:id/members`         | Mitglieder auflisten             | JWT + Member       |
| POST   | `/calendars/:id/invites`         | Mitglied einladen (per E-Mail)   | JWT + Owner        |
| DELETE | `/calendars/:id/members/:userId` | Mitglied entfernen               | JWT + Owner        |
| PATCH  | `/calendars/:id/members/me/mute` | Benachrichtigungen stummschalten | JWT + Member       |
| GET    | `/calendars/:id/memos`           | Memos auflisten                  | JWT + Member       |
| POST   | `/calendars/:id/memos`           | Memo erstellen                   | JWT + Member       |
| PATCH  | `/calendars/:id/memos/:memoId`   | Memo bearbeiten                  | JWT + Author       |
| DELETE | `/calendars/:id/memos/:memoId`   | Memo löschen                     | JWT + Author/Owner |
| GET    | `/calendars/:id/activity`        | Aktivitäts-Feed                  | JWT + Member       |

#### Events (`/api/v1/events/...`)

| Method | Path                              | Beschreibung                                           | Auth               |
| ------ | --------------------------------- | ------------------------------------------------------ | ------------------ |
| GET    | `/events`                         | Events im Zeitraum (`?calendar_id&start&end`)          | JWT + Member       |
| POST   | `/events`                         | Event erstellen                                        | JWT + Member       |
| GET    | `/events/search`                  | Events suchen (`?q&calendar_ids&from&to`)              | JWT                |
| GET    | `/events/:id`                     | Event-Details                                          | JWT + Member       |
| PATCH  | `/events/:id`                     | Event bearbeiten (`?scope=this\|this_and_future\|all`) | JWT + Member       |
| DELETE | `/events/:id`                     | Event löschen (`?scope=...`)                           | JWT + Member       |
| POST   | `/events/:id/copy`                | Event duplizieren                                      | JWT + Member       |
| PATCH  | `/events/:id/pin`                 | Event anheften/lösen                                   | JWT + Member       |
| GET    | `/events/:id/attendees`           | Teilnehmer auflisten                                   | JWT + Member       |
| POST   | `/events/:id/attendees`           | Teilnehmer hinzufügen                                  | JWT + Member       |
| PATCH  | `/events/:id/attendees/me`        | Eigene Teilnahme setzen                                | JWT + Member       |
| GET    | `/events/:id/comments`            | Kommentare laden                                       | JWT + Member       |
| POST   | `/events/:id/comments`            | Kommentar posten                                       | JWT + Member       |
| PATCH  | `/events/:id/comments/:commentId` | Kommentar bearbeiten                                   | JWT + Author       |
| DELETE | `/events/:id/comments/:commentId` | Kommentar löschen                                      | JWT + Author/Owner |

#### Tasks (`/api/v1/tasks/...`)

| Method | Path                            | Beschreibung                                        | Auth         |
| ------ | ------------------------------- | --------------------------------------------------- | ------------ |
| GET    | `/tasks`                        | Tasks auflisten (`?calendar_id&status&assigned_to`) | JWT          |
| POST   | `/tasks`                        | Task erstellen                                      | JWT          |
| GET    | `/tasks/:id`                    | Task-Details                                        | JWT + Member |
| PATCH  | `/tasks/:id`                    | Task bearbeiten                                     | JWT + Member |
| DELETE | `/tasks/:id`                    | Task löschen                                        | JWT + Member |
| GET    | `/tasks/:id/checklists`         | Checklisten-Items                                   | JWT + Member |
| POST   | `/tasks/:id/checklists`         | Checklist-Item hinzufügen                           | JWT + Member |
| PATCH  | `/tasks/:id/checklists/:itemId` | Item abhaken/bearbeiten                             | JWT + Member |
| DELETE | `/tasks/:id/checklists/:itemId` | Item löschen                                        | JWT + Member |

#### Notifications (`/api/v1/notifications/...`)

| Method | Path                      | Beschreibung               | Auth |
| ------ | ------------------------- | -------------------------- | ---- |
| GET    | `/notifications`          | Eigene Benachrichtigungen  | JWT  |
| PATCH  | `/notifications/:id/read` | Als gelesen markieren      | JWT  |
| POST   | `/notifications/read-all` | Alle als gelesen markieren | JWT  |

#### Sync (`/api/v1/sync/...`)

| Method | Path           | Beschreibung                    | Auth |
| ------ | -------------- | ------------------------------- | ---- |
| GET    | `/sync/events` | SSE-Stream für Echtzeit-Updates | JWT  |

#### Health

| Method | Path      | Beschreibung              | Auth |
| ------ | --------- | ------------------------- | ---- |
| GET    | `/health` | Backend + DB Health Check | Nein |

---

### Request/Response-Beispiele

#### Event erstellen

```http
POST /api/v1/events
Authorization: Bearer <access_token>
Content-Type: application/json

{
  "calendar_id": "uuid",
  "title": "Familien-Meeting",
  "start_at": "2026-05-10T14:00:00Z",
  "end_at": "2026-05-10T15:00:00Z",
  "all_day": false,
  "location": "Wohnzimmer",
  "label_color": "#FF6B6B",
  "url": "https://meet.example.com/xyz",
  "description": "Monatliches Treffen",
  "recurrence_rule": "FREQ=MONTHLY",
  "reminder_offsets": [15, 1440]
}

HTTP/1.1 201 Created
{
  "data": {
    "id": "uuid",
    "calendar_id": "uuid",
    "created_by": "uuid",
    "title": "Familien-Meeting",
    "start_at": "2026-05-10T14:00:00.000Z",
    "end_at": "2026-05-10T15:00:00.000Z",
    "all_day": false,
    "location": "Wohnzimmer",
    "label_color": "#FF6B6B",
    "url": "https://meet.example.com/xyz",
    "description": "Monatliches Treffen",
    "recurrence_rule": "FREQ=MONTHLY",
    "is_pinned": false,
    "status": "confirmed",
    "version": 1,
    "created_at": "2026-05-01T10:00:00.000Z",
    "updated_at": "2026-05-01T10:00:00.000Z",
    "deleted_at": null
  },
  "error": null
}
```

#### Konflikt (409)

```json
{
  "data": null,
  "error": {
    "code": "CONFLICT",
    "message": "Event was modified by another user",
    "details": {
      "your_changes": { "title": "Lokaler Titel" },
      "current_server_state": { "...": "aktueller Event" },
      "reason": "field_conflict",
      "conflicting_fields": ["title"]
    }
  }
}
```

Event-Updates dürfen zusätzlich `base_values` mit den Originalwerten der absichtlich
geänderten Felder senden. Bei einer veralteten `version` vergleicht der Server pro Feld:
unabhängige Änderungen werden zusammengeführt, widersprüchliche Werte desselben Felds
bleiben 409. Ohne verwendbare Ausgangswerte bleibt die bisherige strikte 409-Regel
erhalten. `base_values` enthält bewusst nur Felder, die der Client tatsächlich geändert
hat; Auslassen und `null` bleiben verschieden.

Für Serienvorkommen ist `occurrence_start` im Query die unveränderliche ursprüngliche
RRULE-Position und nicht das gegebenenfalls verschobene angezeigte Datum. Responses tragen
`recurrence_series_id`, `occurrence_start` und `series_version`. Für einen Override bleibt
`version` die Version der Override-Zeile; `series_version` ist die getrennte Version des
zugehörigen Masters. Ein bereits gelöschtes Ziel liefert weiterhin 409, mit
`reason: "target_deleted"` und dem ursprünglichen `occurrence_start`; es wird nie
automatisch wiederhergestellt. Task-Konflikte verwenden diese Event-Regel nicht.

#### Wave-1-Client-Handoff (#160, bewusst noch nicht umgesetzt)

- **Android:** DTO/Room/Queue müssen Serien- und Override-Version getrennt speichern,
  bestätigte Dirty-Zeilen anhand der tatsächlich persistierten Werte bereinigen und
  `base_values` plus unverändertes `occurrence_start` pro Mutation konservieren. Ein
  `target_deleted`-Ergebnis muss den Editor schließen, den lokalen Entwurf verwerfen und
  die Mutation entfernen. Der bestehende Task-Queue-/Konfliktpfad bleibt unverändert.
- **Web:** Editor und Kalenderbewegung müssen nur absichtlich geänderte Felder mit den
  zugehörigen Originalwerten senden, originale Vorkommensidentität bei Bewegungen behalten
  und `series_version`/`target_deleted` getrennt vom Override-Konflikt behandeln.

Android-Room/Queue-Änderungen und Web-UI/Konfliktaktionen sind in dieser Backend-Welle
ausdrücklich nachgelagert.

#### SSE-Stream

```
GET /api/v1/sync/events
Authorization: Bearer <token>

data: {"type":"calendar_event_updated","payload":{"action":"created","event":{...}}}
data: {"type":"calendar_event_updated","payload":{"action":"deleted","event_id":"uuid"}}
data: {"type":"comment_posted","payload":{"event_id":"uuid","comment":{...}}}
data: {"type":"activity_logged","payload":{"calendar_id":"uuid","entry":{...}}}
data: {"type":"memo_updated","payload":{"calendar_id":"uuid","memo":{...}}}
```

### Fehler-Codes

| Code                 | HTTP | Bedeutung                      |
| -------------------- | ---- | ------------------------------ |
| `VALIDATION_ERROR`   | 400  | Ungültige Eingabe (Zod-Fehler) |
| `UNAUTHORIZED`       | 401  | Kein oder ungültiger Token     |
| `FORBIDDEN`          | 403  | Kein Zugriff auf Ressource     |
| `RESOURCE_NOT_FOUND` | 404  | Ressource nicht gefunden       |
| `CONFLICT`           | 409  | Optimistic-Lock-Konflikt       |
| `RATE_LIMITED`       | 429  | Zu viele Anfragen              |
| `INTERNAL_ERROR`     | 500  | Unerwarteter Fehler            |

---

## D — Implementierungsplan

### Phase 1: MVP Backend (bereits abgeschlossen)

**Ziel**: Stabiles REST-API mit Auth, Kalender, Events, Tasks, SSE, Docker  
**Status**: ✅ Fertiggestellt

Enthält:

- JWT-Auth mit Refresh-Token-Rotation
- Kalender CRUD + Mitglieder/Einladungen
- Events CRUD + Wiederholung + Attendees + Reminders + `label_color` + `url`
- Tasks CRUD mit Priorität/Status
- SSE Echtzeit-Sync
- Konfliktauflösung (optimistic locking)
- Docker Compose + Caddy + PostgreSQL

---

### Phase 2: Web Frontend (teilweise abgeschlossen)

**Ziel**: Vollständige Next.js-App mit Kalender, Tasks, Einstellungen  
**Status**: 🔄 In Arbeit (~70% fertig)

#### ✅ Bereits implementiert

- Login / Registrierung mit JWT
- Kalenderansicht (Monat/Woche/Tag mit FullCalendar)
- Event-Editor-Dialog (Erstellen/Bearbeiten)
- Aufgaben-Board (TaskBoard + TaskEditorDialog)
- Profil-Einstellungen / Kalender-Einstellungen
- SSE-Client für Echtzeit-Updates
- Kalender-Sidebar mit Mitgliederverwaltung
- Benachrichtigungs-Glocke (NotificationBell)
- Einladungs-Inbox (InviteInbox)
- Konflikt-Dialog (ConflictDialog)

#### ❌ Fehlt (zu implementieren)

**2a — Event Label & Drag-and-Drop** (1–2 Tage)

- [ ] Label-Farbe in `EventEditorDialog` als Farbpicker (8 Vorschläge + Custom)
- [ ] Recurrence-Picker: Dropdown statt rohem RRULE-Input; "Benutzerdefiniert" zeigt RRULE-Feld
- [ ] Reminder-Selector: Dropdown (Keine / 5 Min / 15 Min / 30 Min / 1 Std / 1 Tag / 1 Woche)
- [ ] URL-Feld in Event-Editor
- [ ] `label_color` auf FullCalendar-Event-Chips anwenden
- [ ] Drag-and-Drop aktivieren (`editable={true}`) mit Konflikt-Handling

  ```
  Neue Dateien:
  apps/web/src/components/calendar/LabelColorPicker.tsx
  apps/web/src/components/calendar/RecurrencePicker.tsx
  apps/web/src/components/calendar/ReminderPicker.tsx
  ```

**2b — Event-Detail-Sheet** (1–2 Tage)

- [ ] Neues `EventDetailSheet.tsx` (Side Drawer): read-only Ansicht vor Edit
- [ ] Teilnahme-Buttons: Zusagen / Vielleicht / Absagen
- [ ] Teilnehmer-Liste (Avatare + Status-Badge)
- [ ] "Duplizieren"-Button → `POST /events/:id/copy`
- [ ] "Anheften"-Toggle → `PATCH /events/:id/pin`

  ```
  Neue Dateien:
  apps/web/src/components/calendar/EventDetailSheet.tsx
  apps/web/src/components/calendar/AttendingToggle.tsx
  ```

**2c — Event-Kommentare** (1–2 Tage)

- [ ] Kommentar-Thread-Komponente im EventDetailSheet
- [ ] Posten, Bearbeiten, Löschen eigener Kommentare
- [ ] Neue Kommentare via SSE in Echtzeit

  ```
  Neue Dateien:
  apps/web/src/components/calendar/EventComments.tsx
  ```

**2d — Event-Suche** (1 Tag)

- [ ] `EventSearchModal.tsx` mit `Cmd+K`-Shortcut
- [ ] Debounced Input → `GET /api/v1/events/search?q=...`
- [ ] Ergebnis-Liste mit Kalenderfarbe, Datum, Ort
- [ ] Klick öffnet EventDetailSheet

  ```
  Neue Dateien:
  apps/web/src/components/calendar/EventSearchModal.tsx
  ```

**2e — Memos** (1–2 Tage)

- [ ] `MemosPanel.tsx` — Inline-Erstellen, Bearbeiten, Sortieren, Löschen
- [ ] Zugang über Kalender-Sidebar
- [ ] Memos-Tab in Kalender-Seite

  ```
  Neue Dateien:
  apps/web/src/components/calendar/MemosPanel.tsx
  ```

**2f — Aktivitäts-Feed** (1 Tag)

- [ ] `ActivityFeed.tsx` — Side-Panel mit letzten 50 Aktionen
- [ ] SSE-basiert oder 60s-Polling
- [ ] Anzeige: Avatar, Aktion-Text, Zeitstempel

  ```
  Neue Dateien:
  apps/web/src/components/calendar/ActivityFeed.tsx
  ```

**2g — Task-Checklisten** (1 Tag)

- [ ] Checklist-Items in `TaskEditorDialog`
- [ ] Abhaken per Checkbox, Hinzufügen per Enter, Löschen per Button

**Acceptance Criteria Phase 2 (komplett):**

- Event erstellen mit Farbe → Chip zeigt Farbe auf Kalender
- Event per Drag-and-Drop verschieben → Backend wird aktualisiert
- Event anklicken → Detail-Sheet öffnet (nicht direkt Editor)
- Teilnahme-Status setzen → andere Mitglieder sehen Update per SSE
- Kommentar posten → erscheint sofort bei allen Mitgliedern
- `Cmd+K` öffnet Suche → Tipp-Ergebnis erscheint nach 300ms
- Memo erstellen → sichtbar für alle Kalender-Mitglieder
- Aktivitäts-Feed zeigt letzte Aktionen

**Risiken Phase 2:**

| Risiko                                          | Wahrscheinlichkeit | Maßnahme                             |
| ----------------------------------------------- | ------------------ | ------------------------------------ |
| FullCalendar Drag-and-Drop + SSE Race Condition | Mittel             | Optimistic Update + `version`-Check  |
| EventDetailSheet mobile Layout                  | Niedrig            | Responsive Tailwind-Classes          |
| SSE-Verbindung bricht ab                        | Mittel             | Auto-Reconnect bereits im SSE-Client |

---

### Phase 3: Backend Neue Features (2–3 Tage)

**Ziel**: Alle fehlenden Backend-Endpunkte für Phase-2-Features implementieren

**Deliverables:**

- [ ] DB-Migration: `event_comments`, `memos`, `activity_log`, `task_checklists`, `is_pinned`, `notify_muted`, `sort_order`, `cover_image`, `last_seen_at`
- [ ] `GET|POST|PATCH|DELETE /api/v1/events/:id/comments`
- [ ] `GET|POST|PATCH|DELETE /api/v1/calendars/:id/memos`
- [ ] `GET /api/v1/calendars/:id/activity` (Cursor-basiert)
- [ ] `GET /api/v1/events/search?q=...` (ILIKE + optional tsvector)
- [ ] `POST /api/v1/events/:id/copy`
- [ ] `PATCH /api/v1/events/:id/pin`
- [ ] `PATCH /api/v1/calendars/:id/members/me/mute`
- [ ] `GET|POST|PATCH|DELETE /api/v1/tasks/:id/checklists/:itemId`
- [ ] Activity-Log Hooks in Events/Tasks/Memos Service
- [ ] SSE-Broadcasts für Kommentare, Memos, Aktivitäten

**Acceptance Criteria:**

- Alle neuen Endpunkte liefern korrekte HTTP-Status-Codes
- Kommentare werden nur Kalender-Mitgliedern angezeigt (kein IDOR)
- Activity-Log Cursor-Pagination funktioniert korrekt
- Search findet Events über mehrere Kalender (nur zugängliche)
- `copy` dupliziert alle Felder außer `id`, `created_at`, `version`

---

### Phase 4: Android App (4–6 Tage)

**Ziel**: Kotlin Compose App mit Offline-First-Architektur

**Deliverables:**

- [ ] Room-DB Entities: `EventEntity`, `TaskEntity`, `CalendarEntity`, `PendingMutationEntity`
- [ ] Offline Mutation Queue: lokale Änderungen bei fehlender Verbindung speichern
- [ ] WorkManager Sync Job: Konfliktlösung + Push beim Reconnect
- [ ] Screens: Login, Kalender (Monat/Woche), Event-Detail, Event-Editor, Aufgaben, Einstellungen
- [ ] Event-Editor mit: Farb-Chips, URL, Reminder, Teilnahme, Wiederholung-Dropdown
- [ ] Push-Benachrichtigungen via ntfy / UnifiedPush
- [ ] `label_color`, `url`, `is_pinned` in Room-Entities und UI

**Acceptance Criteria:**

- Offline Event erstellen → bei Sync im Backend und anderen Clients sichtbar
- Konflikt-Dialog erscheint wenn Server-Version neuer als lokale Version
- Push-Benachrichtigung für Reminder wird um korrekte Uhrzeit ausgelöst

---

### Phase 5: Self-Hosting Deployment (bereits großteils vorhanden)

**Status**: ✅ Grundstruktur fertig

- Docker Compose (dev + prod) ✅
- Caddy Reverse Proxy ✅
- Backup-Script (`pg_dump` + 7 Tage täglich) ✅
- Restore-Script ✅
- Deploy-Script ✅
- CI/CD (GitHub Actions) ✅

**Noch fehlend:**

- [ ] Uptime Kuma Monitoring-Config im Docker Compose
- [ ] `HEALTHCHECK` im Backend-Dockerfile
- [ ] Disk-Space-Alert-Script (`df -h` > 80% → ntfy-Alarm)
- [ ] Dependabot-Konfiguration für automatische Security-Updates

---

## E — Projektstruktur

```
timeleaf/
├── .github/
│   ├── concepts/
│   │   ├── timeleaf-concept.md         ← dieses Dokument
│   │   └── timetree-feature-parity.md
│   ├── instructions/                   ← Coding-Standards
│   ├── skills/                         ← Spezialisierte Agent-Skills
│   ├── agents/                         ← Agent-Definitionen
│   └── workflows/
│       ├── ci.yml                      ← Lint, Test, Build
│       └── deploy.yml                  ← Deploy auf Self-Hosted
│
├── packages/
│   ├── shared/                         ← Geteilt zwischen Backend + Web
│   │   └── src/
│   │       ├── schemas/
│   │       │   ├── event.schema.ts
│   │       │   ├── task.schema.ts
│   │       │   ├── calendar.schema.ts
│   │       │   ├── comment.schema.ts   ← NEU
│   │       │   ├── memo.schema.ts      ← NEU
│   │       │   ├── activity.schema.ts  ← NEU
│   │       │   └── attending.schema.ts ← NEU
│   │       ├── types/index.ts
│   │       ├── errors.ts
│   │       ├── api-client.ts
│   │       └── index.ts
│   │
│   └── backend/                        ← Fastify API Server
│       ├── Dockerfile
│       ├── src/
│       │   ├── app.ts                  ← Plugin-Registrierung
│       │   ├── server.ts               ← HTTP-Server Start
│       │   ├── config.ts               ← Env-Variablen
│       │   ├── db/
│       │   │   ├── index.ts            ← pg Pool
│       │   │   └── migrations/
│       │   │       ├── 001_init.sql
│       │   │       └── 002_feature_parity.sql  ← NEU
│       │   ├── middleware/
│       │   │   ├── authenticate.ts
│       │   │   └── authorize.ts
│       │   ├── plugins/
│       │   │   ├── cors.ts
│       │   │   └── health.ts
│       │   ├── auth/
│       │   │   ├── auth.routes.ts
│       │   │   ├── auth.service.ts
│       │   │   └── auth.repo.ts
│       │   ├── users/
│       │   │   ├── users.routes.ts
│       │   │   ├── users.service.ts
│       │   │   └── users.repo.ts
│       │   ├── calendars/
│       │   │   ├── calendars.routes.ts
│       │   │   ├── calendars.service.ts
│       │   │   ├── calendars.repo.ts
│       │   │   ├── memos.routes.ts     ← NEU
│       │   │   ├── memos.repo.ts       ← NEU
│       │   │   └── activity.routes.ts  ← NEU
│       │   ├── events/
│       │   │   ├── events.routes.ts
│       │   │   ├── events.service.ts
│       │   │   ├── events.repo.ts
│       │   │   ├── comments.routes.ts  ← NEU
│       │   │   ├── comments.repo.ts    ← NEU
│       │   │   └── search.routes.ts    ← NEU
│       │   ├── tasks/
│       │   │   ├── tasks.routes.ts
│       │   │   ├── tasks.service.ts
│       │   │   ├── tasks.repo.ts
│       │   │   └── checklists.routes.ts ← NEU
│       │   ├── notifications/
│       │   │   ├── notifications.routes.ts
│       │   │   ├── notifications.service.ts
│       │   │   └── notifications.repo.ts
│       │   └── sync/
│       │       ├── sse.ts
│       │       └── sync.routes.ts
│       └── tests/
│           ├── auth.test.ts
│           ├── calendars.test.ts
│           ├── events.test.ts
│           └── ...
│
├── apps/
│   └── web/                            ← Next.js Frontend
│       ├── Dockerfile
│       └── src/
│           ├── middleware.ts           ← Auth-Guard
│           ├── app/
│           │   ├── layout.tsx
│           │   ├── page.tsx
│           │   ├── providers.tsx
│           │   ├── (auth)/
│           │   │   ├── login/page.tsx
│           │   │   └── register/page.tsx
│           │   └── (protected)/
│           │       ├── layout.tsx
│           │       ├── calendar/page.tsx
│           │       ├── tasks/page.tsx
│           │       └── settings/page.tsx
│           ├── components/
│           │   ├── app-shell/
│           │   │   ├── AppShell.tsx
│           │   │   ├── BootstrapProvider.tsx
│           │   │   └── SyncProvider.tsx
│           │   ├── calendar/
│           │   │   ├── EventEditorDialog.tsx      ← erweitern
│           │   │   ├── EventDetailSheet.tsx       ← NEU
│           │   │   ├── EventComments.tsx          ← NEU
│           │   │   ├── EventSearchModal.tsx       ← NEU
│           │   │   ├── CalendarSidebar.tsx        ← erweitern
│           │   │   ├── CalendarAdminSheet.tsx
│           │   │   ├── MemosPanel.tsx             ← NEU
│           │   │   ├── ActivityFeed.tsx           ← NEU
│           │   │   ├── LabelColorPicker.tsx       ← NEU
│           │   │   ├── RecurrencePicker.tsx       ← NEU
│           │   │   ├── ReminderPicker.tsx         ← NEU
│           │   │   └── AttendingToggle.tsx        ← NEU
│           │   ├── CalendarClient.tsx             ← erweitern (DnD, Farben)
│           │   ├── ConflictDialog.tsx
│           │   ├── TaskBoard.tsx                  ← erweitern (Checklisten)
│           │   ├── tasks/TaskEditorDialog.tsx     ← erweitern (Checklisten)
│           │   ├── members/InviteInbox.tsx
│           │   ├── notifications/NotificationBell.tsx
│           │   └── settings/
│           │       ├── ProfileSettings.tsx
│           │       └── CalendarSettings.tsx
│           └── lib/
│               ├── api.ts
│               ├── query-client.ts
│               └── sse-client.ts
│
├── android/
│   └── app/src/main/kotlin/com/timeleaf/
│       ├── domain/
│       │   ├── model/
│       │   │   ├── Event.kt
│       │   │   ├── Task.kt
│       │   │   └── Calendar.kt
│       │   └── usecase/
│       │       ├── CreateEventUseCase.kt
│       │       ├── SyncCalendarUseCase.kt
│       │       └── ...
│       ├── data/
│       │   ├── db/
│       │   │   ├── AppDatabase.kt
│       │   │   └── entity/
│       │   │       ├── EventEntity.kt
│       │   │       ├── TaskEntity.kt
│       │   │       └── PendingMutationEntity.kt
│       │   ├── repository/
│       │   └── sync/
│       │       └── SyncWorker.kt
│       └── ui/
│           ├── calendar/
│           ├── tasks/
│           └── settings/
│
├── infrastructure/
│   ├── docker-compose.yml              ← Dev
│   ├── docker-compose.prod.yml         ← Prod
│   ├── Caddyfile
│   ├── postgres/
│   │   └── init.sql
│   └── scripts/
│       ├── backup.sh
│       ├── restore.sh
│       └── deploy.sh
│
├── tests/
│   └── e2e/
│       └── full-app-qa.spec.ts
│
├── package.json                        ← pnpm workspace root
├── pnpm-workspace.yaml
├── tsconfig.base.json
└── README.md
```

---

## F — Teststrategie

### Unit Tests (Jest — `packages/backend/tests/`)

**Prioritäre Test-Cases:**

```typescript
// Auth
test('argon2id hash für neues Passwort erstellt', ...)
test('JWT wird mit RS256 signiert, Algorithmus erzwungen bei verify', ...)
test('Refresh-Token-Rotation: altes Token nach Nutzung invalidiert', ...)
test('Access Token läuft nach 15 Min ab', ...)

// Events
test('label_color null wenn nicht angegeben (Default)', ...)
test('HexColorSchema lehnt ungültiges Format ab', ...)
test('z.string().url() lehnt Nicht-URL-Werte ab', ...)
test('reminder_offsets mit negativen Werten abgelehnt', ...)
test('reminder_offsets max 3 Einträge erlaubt', ...)
test('RRULE "FREQ=WEEKLY;BYDAY=MO" korrekt gespeichert', ...)
test('Event-Kopie erhält neue UUID und version=1', ...)

// Konflikt
test('version mismatch wirft ConflictError mit Details', ...)
test('ConflictError enthält yourVersion und serverState', ...)

// Berechtigungen
test('requireCalendarMember wirft 403 für Nicht-Mitglied', ...)
test('Nur Owner kann Kalender löschen', ...)
test('Nutzer kann nur eigene Kommentare löschen', ...)

// Tasks
test('Checklist-Item checked=true persistiert', ...)
test('Checklist-Item sort_order korrekt gesetzt', ...)
```

### Integration Tests (Supertest + Test-DB)

```typescript
// Event-Comments
test('POST /events/:id/comments erstellt Kommentar', ...)
test('GET /events/:id/comments gibt nur nicht-gelöschte zurück', ...)
test('DELETE /events/:id/comments/:id fremder Kommentar → 403', ...)
test('Nicht-Mitglied kann nicht kommentieren → 403', ...)

// Memos
test('POST /calendars/:id/memos erstellt Memo', ...)
test('PATCH /calendars/:id/memos/:id aktualisiert body + sort_order', ...)
test('DELETE /calendars/:id/memos/:id soft-delete', ...)

// Suche
test('GET /events/search?q=meeting findet Events mit "meeting" im Titel', ...)
test('Suche gibt nur Events zurück für die der Nutzer Mitglied ist', ...)
test('Suche gibt keine gelöschten Events zurück', ...)

// Drag-and-Drop (PATCH)
test('PATCH /events/:id mit neuer start_at/end_at aktualisiert Zeiten', ...)
test('PATCH /events/:id mit falschem version gibt 409', ...)

// Attending
test('PATCH /events/:id/attendees/me setzt response_status=accepted', ...)
test('Nicht-Mitglied kann Attendance nicht setzen → 403', ...)

// Activity Log
test('Event erstellen schreibt activity_log-Eintrag', ...)
test('GET /calendars/:id/activity gibt Items korrekt paginiert zurück', ...)
test('Cursor-Pagination gibt konsistente Reihenfolge', ...)

// Token Security
test('Refresh Token kann nur einmal verwendet werden', ...)
test('Widerrufenes Token gibt 401', ...)
```

### E2E Tests (Playwright — `tests/e2e/`)

```typescript
// Auth
test('Login-Seite lädt korrekt', ...)
test('Login mit korrekten Credentials → Kalender-Seite', ...)
test('Login mit falschem Passwort → Fehlermeldung', ...)
test('Registrierung neuer Nutzer', ...)
test('Logout → zurück zu Login', ...)

// Kalender
test('Kalender-Ansicht nach Login sichtbar', ...)
test('Navigation zu Woche/Tag-Ansicht', ...)
test('Vorheriger/nächster Monat', ...)

// Events
test('Neues Event erstellen mit Label-Farbe → Chip zeigt Farbe', ...)
test('Event anklicken → Detail-Sheet öffnet', ...)
test('Teilnahme-Status setzen → Badge aktualisiert', ...)
test('Event per Drag-and-Drop verschieben', ...)
test('Event duplizieren → Neues Event erscheint', ...)
test('Event suchen mit Cmd+K → Ergebnis erscheint', ...)
test('Kommentar auf Event posten', ...)

// Tasks
test('Neuen Task erstellen', ...)
test('Task-Dialog öffnen', ...)
test('Task-Status ändern', ...)
test('Checklist-Item hinzufügen und abhaken', ...)

// Memos
test('Memo erstellen im MemosPanel', ...)

// Einstellungen
test('Display-Name in Einstellungen ändern', ...)
test('Kalender-Einstellungen bearbeiten', ...)

// Round-Trip
test('Gleicher Nutzer: Event erstellen → sehen → löschen', ...)
```

### Kritische Test-Cases (Sicherheit & Konsistenz)

| Test                                                          | Priorität |
| ------------------------------------------------------------- | --------- |
| IDOR: Nicht-Mitglied kann Events anderer Kalender nicht lesen | Kritisch  |
| Mass Assignment: `role`-Feld in invite-Body wird ignoriert    | Kritisch  |
| SQL-Injection via Event-Titel in Search                       | Kritisch  |
| XSS via Kommentar-Body (React auto-escape)                    | Kritisch  |
| Concurrent Update: zwei Nutzer editieren gleiche Version      | Hoch      |
| Wiederkehrendes Event: einzelne Ausnahme editieren            | Hoch      |
| Offline Android: Task erstellen → Sync bei Reconnect          | Hoch      |
| Rolle: Member kann Kalender nicht löschen                     | Hoch      |

---

## G — Betriebsstrategie

### Backup

```bash
# Täglich 02:00 Uhr
pg_dump -U $POSTGRES_USER -d $POSTGRES_DB | gzip > backup_$(date +%Y%m%d).sql.gz

# Aufbewahrung: 7 täglich + 4 wöchentlich
# Speicherort: /backups/ (Volume im Docker Compose)
# Restore-Test: Vierteljährlich auf Staging
```

### Update-Strategie

```bash
# Produktions-Update
git pull origin main
docker compose -f infrastructure/docker-compose.prod.yml pull
docker compose -f infrastructure/docker-compose.prod.yml up -d --remove-orphans

# Rollback
git checkout v{prev-tag}
docker compose -f infrastructure/docker-compose.prod.yml up -d
```

Images werden über spezifische Tags (`timeleaf-backend:v1.2.0`) deployt, nie `:latest`.

### Health Checks

```yaml
# docker-compose.prod.yml
healthcheck:
  test: ["CMD", "wget", "-qO-", "http://localhost:3001/health"]
  interval: 30s
  timeout: 10s
  retries: 3
  start_period: 40s
```

Backend `/health`-Response:

```json
{
  "status": "ok",
  "db": "connected",
  "uptime": 12345,
  "version": "1.2.0"
}
```

### Monitoring

- **Uptime Kuma** (Docker Container) überwacht:
  - Backend `/health` alle 60s
  - Frontend alle 60s
  - Postgres über TCP
- **Alerts via ntfy**: Disk > 80%, Container restart > 3x, DB-Verbindungsfehler
- **Logging**: Strukturiertes JSON via Pino, Docker log-Rotation (`max-size: 50m, max-file: 3`)

### Incident Runbook

```bash
# Schritt 1 — Container-Status prüfen
docker compose ps

# Schritt 2 — Fehler-Logs ansehen
docker compose logs backend --tail=100
docker compose logs web --tail=50

# Schritt 3 — Disk-Space prüfen
df -h

# Schritt 4 — Datenbank prüfen
docker compose exec postgres pg_isready -U timeleaf

# Schritt 5 — Manuelle DB-Verbindung
docker compose exec postgres psql -U timeleaf -d timeleaf

# Schritt 6 — Rollback
docker compose down
git checkout v{prev-tag}
docker compose up -d

# Schritt 7 — Backup-Restore (Notfall)
./infrastructure/scripts/restore.sh backup_20260420.sql.gz
```

---

## Feature-Status-Matrix

### Kalender & Events

| Feature                          | Backend | Web      | Android | Priorität |
| -------------------------------- | ------- | -------- | ------- | --------- |
| Mehrere Kalender pro Nutzer      | ✅      | ✅       | ✅      | -         |
| Kalender-Farbe                   | ✅      | ✅       | ✅      | -         |
| Kalender-Titelbild               | ❌      | ❌       | ❌      | Niedrig   |
| Kalender-Reihenfolge sortieren   | ❌      | ❌       | ❌      | Niedrig   |
| Mitglieder einladen              | ✅      | ✅       | ✅      | -         |
| Mitglied entfernen               | ✅      | ✅       | ❌      | Mittel    |
| Benachrichtigungen stummschalten | ❌      | ❌       | ❌      | Mittel    |
| Event erstellen (Basis)          | ✅      | ✅       | ✅      | -         |
| Event bearbeiten / löschen       | ✅      | ✅       | ✅      | -         |
| Wiederholende Events (RRULE)     | ✅      | ✅ (raw) | ✅      | -         |
| Wiederholung-Dropdown (UX)       | ✅      | ❌       | ❌      | Hoch      |
| Event-Label-Farbe                | ✅      | ❌       | ❌      | Hoch      |
| Event-URL                        | ✅      | ❌       | ❌      | Hoch      |
| Event-Reminder                   | ✅      | ❌       | ❌      | Hoch      |
| Event-Teilnahme-Status           | ✅      | ❌       | ❌      | Hoch      |
| Event-Detail-Sheet               | -       | ❌       | ❌      | Hoch      |
| Event-Drag-and-Drop              | -       | ❌       | -       | Hoch      |
| Event anheften                   | ❌      | ❌       | ❌      | Mittel    |
| Event duplizieren                | ❌      | ❌       | ❌      | Mittel    |
| Event suchen                     | ❌      | ❌       | ❌      | Hoch      |
| Event-Kommentare                 | ❌      | ❌       | ❌      | Hoch      |
| Monats-Ansicht                   | ✅      | ✅       | ✅      | -         |
| Wochen-Ansicht                   | ✅      | ✅       | ✅      | -         |
| Tag-Ansicht                      | ✅      | ✅       | ✅      | -         |

### Tasks

| Feature                     | Backend | Web | Android | Priorität |
| --------------------------- | ------- | --- | ------- | --------- |
| Task erstellen / bearbeiten | ✅      | ✅  | ✅      | -         |
| Task-Priorität              | ✅      | ✅  | ✅      | -         |
| Task-Status (Kanban)        | ✅      | ✅  | ✅      | -         |
| Task-Zuweisung              | ✅      | ✅  | ✅      | -         |
| Task mit Event verknüpfen   | ✅      | ❌  | ❌      | Mittel    |
| Task-Checklisten            | ❌      | ❌  | ❌      | Hoch      |

### Sonstige Features

| Feature                        | Backend      | Web | Android | Priorität |
| ------------------------------ | ------------ | --- | ------- | --------- |
| Memos (datumlose Notizen)      | ❌           | ❌  | ❌      | Mittel    |
| Aktivitäts-Feed                | ❌           | ❌  | ❌      | Mittel    |
| SSE Echtzeit-Sync              | ✅           | ✅  | -       | -         |
| Offline-First                  | -            | -   | ✅      | -         |
| Push-Benachrichtigungen (ntfy) | ✅ (partial) | ✅  | ✅      | Mittel    |
| Konfliktauflösung              | ✅           | ✅  | ✅      | -         |
| JWT Auth + Refresh-Rotation    | ✅           | ✅  | ✅      | -         |
| Docker Compose Self-Hosting    | ✅           | ✅  | -       | -         |
| Backup / Restore               | ✅           | -   | -       | -         |

### Legende

- ✅ Implementiert und funktionsfähig
- ❌ Fehlt, muss implementiert werden
- \- Nicht zutreffend für diese Plattform
