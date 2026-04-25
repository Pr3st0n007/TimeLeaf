---
name: postgresql-code-review
description: "Expert PostgreSQL code review for schemas, queries, triggers, RLS, and functions. Identifies performance issues, anti-patterns, and security misconfigurations specific to PostgreSQL. Triggers on: review my postgres query, PostgreSQL code review, check my schema, review trigger, check RLS policy, review function, postgres anti-patterns."
argument-hint: "[paste the PostgreSQL schema, query, trigger, or function to review]"
---

# PostgreSQL Code Review

Perform a thorough PostgreSQL-specific code review of the following:

```
${selection}
```

---

## Review Areas

### 1. Schema Design

Check for:
- **Primary keys:** Prefer `BIGSERIAL` or `BIGINT GENERATED ALWAYS AS IDENTITY` over `SERIAL` (int4 overflow risk)
- **Timestamps:** Use `TIMESTAMPTZ` (with timezone) not `TIMESTAMP` (no timezone) — prevents DST bugs
- **Text columns:** Use `CITEXT` (case-insensitive) for email/username columns instead of lowercasing in queries
- **Enum types:** Use `CREATE TYPE ... AS ENUM` for fixed-value columns instead of `VARCHAR` + CHECK constraint
- **Custom domains:** Validate recurring patterns (email, URL, positive amounts) with `CREATE DOMAIN`
- **JSONB vs JSON:** Prefer `JSONB` (indexed, binary) over `JSON` for stored JSON
- **Arrays vs normalized tables:** Flag denormalized arrays where a child table would be more appropriate
- **NOT NULL constraints:** Flag nullable columns that should be non-null
- **Default values:** Ensure `created_at DEFAULT NOW()`, `updated_at DEFAULT NOW()`

### 2. Query Performance

Check for:
- **JSONB operators:** Use `@>` (containment) for indexed JSONB lookups — **not** `->>` with equality (bypasses index)
  ```sql
  -- BAD  (no index support)
  WHERE metadata->>'status' = 'active'
  -- GOOD (uses GIN index)
  WHERE metadata @> '{"status": "active"}'
  ```
- **GIN indexes missing:** Flag unindexed JSONB/array columns used in WHERE clauses
- **Implicit casts in WHERE:** Functions or casts on indexed columns that prevent index use
  ```sql
  -- BAD (disables index on created_at)
  WHERE DATE(created_at) = '2026-01-01'
  -- GOOD
  WHERE created_at >= '2026-01-01' AND created_at < '2026-01-02'
  ```
- **N+1 patterns:** SELECT inside loops; suggest CTEs or JOINs
- **SELECT \*:** Flag in stored functions/views — select explicit columns
- **OFFSET pagination:** For large datasets, suggest cursor-based pagination instead
- **Missing composite indexes:** Single-column index where a composite index would serve the most common query

### 3. Trigger Logic

Check for:
- **Missing `WHEN` clause:** Add `WHEN (OLD.* IS DISTINCT FROM NEW.*)` to `BEFORE UPDATE` triggers to avoid no-op fires
  ```sql
  -- BAD — fires even when nothing changed
  CREATE TRIGGER update_timestamp BEFORE UPDATE ON event
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

  -- GOOD
  CREATE TRIGGER update_timestamp BEFORE UPDATE ON event
  FOR EACH ROW WHEN (OLD.* IS DISTINCT FROM NEW.*)
  EXECUTE FUNCTION set_updated_at();
  ```
- **Trigger function side effects:** Triggers that call external systems (HTTP, email) — suggest deferring via background job
- **Recursive trigger risk:** Triggers that UPDATE the same table without a guard

### 4. Row-Level Security (RLS)

Check for:
- **`SET LOCAL` for tenant context:** Use `SET LOCAL app.current_user_id = ...` in a function/transaction instead of `current_user`
  ```sql
  -- GOOD RLS policy pattern
  CREATE POLICY user_isolation ON calendar_event
    USING (user_id = current_setting('app.current_user_id')::BIGINT);
  ```
- **Missing `FORCE ROW LEVEL SECURITY`:** Table owner bypasses RLS by default — add `ALTER TABLE ... FORCE ROW LEVEL SECURITY`
- **Overly permissive policies:** `USING (true)` grants access to all rows
- **Missing `WITH CHECK`:** UPDATE/INSERT policies should specify `WITH CHECK` to prevent privilege escalation

### 5. Security

Check for:
- **Overly broad privileges:** `GRANT ALL PRIVILEGES ON ALL TABLES` — use granular grants (`SELECT`, `INSERT`, `UPDATE`, `DELETE`)
- **`security definer` functions:** Risk of privilege escalation — ensure `SET search_path = public` at function start
  ```sql
  CREATE FUNCTION fn_AdminTask() RETURNS void
  LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = public
  AS $$ ... $$;
  ```
- **Unparameterized dynamic SQL:** `EXECUTE 'SELECT ... ' || user_input` — use `EXECUTE ... USING $1`

### 6. Code Quality

- Consistent casing for SQL keywords (uppercase)
- Meaningful, consistent naming (snake_case, singular table names)
- Comments on complex queries and functions
- Index naming convention: `idx_<table>_<columns>`

---

## Output Format

For each issue found, report:

```
PRIORITY: [CRITICAL | HIGH | MEDIUM | LOW]
CATEGORY: [Schema | Performance | Trigger | RLS | Security | Code Quality]
LOCATION: [table/function/query name, line if applicable]

ISSUE:
[Describe the problem]

BEFORE:
[Problematic code]

AFTER:
[Fixed code]

WHY:
[Brief explanation of the risk or performance impact]
```

End with a **Summary Table** of all issues and a **Score** (A–F) per category.
