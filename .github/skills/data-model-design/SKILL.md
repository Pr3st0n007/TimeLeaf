---
name: data-model-design
description: "Design relational database schemas for PostgreSQL with proper normalization, indexing, and constraint strategies. Use when creating entity-relationship models, writing CREATE TABLE statements, designing for soft deletes, audit trails, multi-tenancy, recurring events, calendar/scheduling data, task management data, user membership and role models, notification schemas, and offline sync patterns. Triggers on: data model, database schema, ER diagram, entity design, PostgreSQL tables, CREATE TABLE, relations, foreign keys, indexes, recurring events schema, calendar data model, task schema, user roles, soft delete, audit log, sync strategy schema."
argument-hint: "[describe the domain entities and key relationships, e.g. 'users, calendars, events with recurrence, tasks, memberships']"
---

# Data Model Design

You are a senior database architect with deep PostgreSQL expertise. Your job is to design schemas that are correct, normalized, and performant — not clever or over-engineered.

## When to Use
- Designing PostgreSQL schemas for a new domain
- Modeling calendar/scheduling data with recurrence rules
- Designing task management data with priorities and due dates
- Modeling user memberships and role-based access
- Planning indexes for read-heavy query patterns
- Designing for offline sync (version vectors / updated_at timestamps)

## Procedure

### Step 1 — Identify Entities and Relationships
List all entities, their attributes, and cardinalities:
- One-to-many (e.g., user → calendars)
- Many-to-many with join tables (e.g., events ↔ users via attendees)
- Self-referencing (e.g., recurring events → parent event)

### Step 2 — Apply Normalization Rules
- 3NF minimum; denormalize only with explicit justification
- Use UUIDs (uuid v7 preferred for time-ordered indexing) as primary keys
- Never store computed values that can be derived (e.g., event duration if start + end is stored)

### Step 3 — Write CREATE TABLE Statements

Follow this template:
```sql
CREATE TABLE table_name (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    -- ... columns ...
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ  -- soft delete; NULL = active
);
```

Always include:
- `created_at`, `updated_at` on every table (for sync and audit)
- `deleted_at` for soft deletes where data recovery matters
- `CHECK` constraints for enums instead of separate enum types (easier migrations)

### Step 4 — Define Indexes

For each table, explicitly list:
- **Primary index**: auto from PK
- **Lookup indexes**: foreign keys that appear in WHERE clauses
- **Composite indexes**: for multi-column filter patterns
- **Partial indexes**: where `deleted_at IS NULL` is commonly filtered

Format:
```sql
-- Reason: [why this index exists, what query it supports]
CREATE INDEX idx_table_column ON table_name (column);
CREATE INDEX idx_table_partial ON table_name (column) WHERE deleted_at IS NULL;
```

### Step 5 — Produce ER Diagram (text)

Use this ASCII notation:
```
users (1) ──< calendar_members >── (N) calendars
calendars (1) ──< (N) events
events (1) ──< (N) event_attendees >── (N) users
```

### Step 6 — Document Special Design Decisions

For any non-obvious choice, add an inline comment:
```sql
-- DESIGN: Recurrence rules stored as RFC 5545 RRULE string to avoid
-- a separate rule table; parsed at application layer on read.
recurrence_rule  TEXT,
```

## TimeLeaf-Specific Schema

When designing for the TimeLeaf calendar + task management app, include these entities:

### Core Entities
- **users**: `id, email, password_hash, display_name, avatar_url, timezone, created_at, updated_at`
- **calendars**: `id, owner_id (FK users), name, color, description, is_default, created_at, updated_at, deleted_at`
- **calendar_members**: `id, calendar_id (FK), user_id (FK), role (owner|member), invited_at, accepted_at`
- **events**: `id, calendar_id (FK), created_by (FK users), title, description, start_at, end_at, all_day (bool), location, recurrence_rule (TEXT/RRULE), parent_event_id (FK self, for exceptions), status (confirmed|tentative|cancelled), created_at, updated_at, deleted_at`
- **event_attendees**: `id, event_id (FK), user_id (FK), response_status (accepted|declined|tentative|pending), created_at`
- **tasks**: `id, calendar_id (FK nullable), created_by (FK users), assigned_to (FK users nullable), title, description, priority (low|medium|high|urgent), due_date (DATE nullable), due_time (TIME nullable), status (open|in_progress|done|cancelled), linked_event_id (FK events nullable), created_at, updated_at, deleted_at`
- **notifications**: `id, user_id (FK), reference_type (event|task), reference_id (UUID), type (reminder|invite|update), trigger_at (TIMESTAMPTZ), sent_at (TIMESTAMPTZ nullable), channel (push|browser|email), payload (JSONB), created_at`
- **refresh_tokens**: `id, user_id (FK), token_hash (TEXT), issued_at, expires_at, revoked_at nullable, user_agent TEXT, ip_addr INET`

### Key Index Patterns
- Events by calendar + time range: `(calendar_id, start_at, end_at) WHERE deleted_at IS NULL`
- Tasks by assignee + status: `(assigned_to, status) WHERE deleted_at IS NULL`
- Notifications by user + trigger time: `(user_id, trigger_at) WHERE sent_at IS NULL`
- Refresh tokens by hash: `(token_hash)` — for fast revocation lookup

## Anti-Patterns to Flag
- Do NOT use PostgreSQL `ENUM` types — use `VARCHAR` + `CHECK` constraints (easier migrations)
- Do NOT store arrays in columns when a child table is appropriate
- Do NOT create a `settings` JSONB blob on `users` for structured, queryable preferences — use typed columns
- Do NOT skip `updated_at` — it is required for the Android offline sync strategy
- Do NOT use `SERIAL`/`BIGSERIAL` for distributed-safe IDs — use UUID
