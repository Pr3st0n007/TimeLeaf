---
name: postgresql-optimization
description: "PostgreSQL-specific performance optimization assistant. Analyzes slow queries, index strategies, execution plans, statistics, and PostgreSQL-native features. Triggers on: optimize postgres query, slow query, missing index, EXPLAIN ANALYZE, postgres performance, query tuning, full-text search postgres, window functions, recursive CTE."
argument-hint: "[paste the slow query and optionally its EXPLAIN ANALYZE output]"
---

# PostgreSQL Performance Optimization

Analyze and optimize the following PostgreSQL query or schema for maximum performance:

```
${selection}
```

---

## Step 1: Diagnose with EXPLAIN

Before optimizing, always capture execution plan data:

```sql
EXPLAIN (ANALYZE, BUFFERS, FORMAT TEXT)
<your query here>;
```

Key metrics to inspect:
- **Seq Scan vs Index Scan:** Seq Scan on large tables = missing index
- **Nested Loop vs Hash Join:** Nested loop is slow on large result sets
- **Rows estimate vs actual:** Large discrepancy = stale statistics → run `ANALYZE <table>`
- **Shared hit/read buffers:** High `read` = data not in cache (I/O bound)
- **Actual Time:** Identify the slowest node in the plan

Use **`pg_stat_statements`** to find top slow queries in production:
```sql
SELECT query, mean_exec_time, calls, total_exec_time
FROM pg_stat_statements
ORDER BY mean_exec_time DESC
LIMIT 20;
```

---

## Step 2: Index Strategies

### Composite Index Column Order
Place the most selective column first, then equality columns before range columns:

```sql
-- Query: WHERE user_id = $1 AND status = $2 AND created_at > $3
-- GOOD: equality columns first, range column last
CREATE INDEX idx_event_user_status_created
  ON calendar_event (user_id, status, created_at);
```

### Partial Index (Filter Frequently Queried Subsets)
```sql
-- Only index active (non-deleted) rows
CREATE INDEX idx_event_active_start
  ON calendar_event (user_id, start_at)
  WHERE deleted_at IS NULL;
```

### Expression Index (Functions in WHERE)
```sql
-- Query: WHERE LOWER(email) = $1
CREATE INDEX idx_user_email_lower ON "user" (LOWER(email));
```

### Covering Index (Index-Only Scan)
Include all projected columns to avoid heap fetch:
```sql
-- Query: SELECT id, title FROM event WHERE user_id = $1 ORDER BY start_at
CREATE INDEX idx_event_covering
  ON calendar_event (user_id, start_at)
  INCLUDE (id, title);
```

### GIN Index for JSONB and Arrays
```sql
CREATE INDEX idx_event_metadata ON calendar_event USING GIN (metadata);
CREATE INDEX idx_event_tags     ON calendar_event USING GIN (tags);

-- Use @> operator (not ->>) to benefit from GIN index
WHERE metadata @> '{"category": "meeting"}'
```

### BRIN Index for Time-Series Tables
For insert-ordered tables (events, logs) where data is physically sorted by time:
```sql
CREATE INDEX idx_event_log_created_brin ON event_log USING BRIN (created_at);
-- Much smaller than B-tree, effective for time-range queries on ordered data
```

---

## Step 3: Query Rewriting

### Cursor-Based Pagination (Replace OFFSET)
```sql
-- BAD: OFFSET scans and discards rows
SELECT * FROM calendar_event ORDER BY id LIMIT 20 OFFSET 1000;

-- GOOD: cursor-based, O(log n) with index
SELECT id, title, start_at
FROM calendar_event
WHERE id > $1  -- last seen id from previous page
  AND deleted_at IS NULL
ORDER BY id
LIMIT 20;
```

### Window Functions (Replace Self-Joins)
```sql
-- Rank events per user by start time
SELECT
  id,
  user_id,
  title,
  start_at,
  ROW_NUMBER() OVER (PARTITION BY user_id ORDER BY start_at) AS rank
FROM calendar_event
WHERE deleted_at IS NULL;
```

### Recursive CTEs (Hierarchical Data)
```sql
-- Traverse category hierarchy
WITH RECURSIVE category_tree AS (
  SELECT id, name, parent_id, 0 AS depth
  FROM category WHERE id = $1

  UNION ALL

  SELECT c.id, c.name, c.parent_id, ct.depth + 1
  FROM category c
  JOIN category_tree ct ON c.parent_id = ct.id
)
SELECT * FROM category_tree ORDER BY depth;
```

### Full-Text Search with tsvector
```sql
-- Add tsvector column for efficient search
ALTER TABLE calendar_event ADD COLUMN search_vector TSVECTOR;

-- Update on insert/update via trigger
CREATE TRIGGER tsvector_update BEFORE INSERT OR UPDATE ON calendar_event
FOR EACH ROW EXECUTE FUNCTION
  tsvector_update_trigger(search_vector, 'pg_catalog.english', title, description);

-- GIN index for fast FTS
CREATE INDEX idx_event_search ON calendar_event USING GIN (search_vector);

-- Query with ranking
SELECT id, title, ts_rank(search_vector, query) AS rank
FROM calendar_event, to_tsquery('english', $1) query
WHERE search_vector @@ query
ORDER BY rank DESC;
```

### CTE vs Subquery
In PostgreSQL ≥ 12, CTEs are **not** optimization fences by default.
Use `WITH ... AS MATERIALIZED` to force materialization if the CTE is referenced multiple times and the subplan is expensive.

---

## Step 4: Statistics and Maintenance

```sql
-- Refresh table statistics (run after bulk loads)
ANALYZE calendar_event;

-- Increase statistics target for low-cardinality columns
ALTER TABLE calendar_event ALTER COLUMN status SET STATISTICS 500;

-- Reclaim space after many deletes/updates
VACUUM ANALYZE calendar_event;

-- Check table bloat
SELECT schemaname, tablename, n_dead_tup, n_live_tup,
       round(n_dead_tup::numeric / NULLIF(n_live_tup + n_dead_tup, 0) * 100, 2) AS dead_pct
FROM pg_stat_user_tables
ORDER BY dead_pct DESC NULLS LAST;
```

---

## Step 5: PostgreSQL Extensions

| Extension | Purpose | Use Case |
|-----------|---------|----------|
| `pg_trgm` | Trigram similarity | LIKE/ILIKE optimization, fuzzy search |
| `uuid-ossp` | UUID generation | `uuid_generate_v4()` |
| `pgcrypto` | Cryptographic functions | `gen_random_uuid()`, hashing |
| `pg_stat_statements` | Query statistics | Identify top slow queries |
| `btree_gin` | GIN for btree types | Multi-column GIN indexes |

```sql
-- Enable trigram index for LIKE queries
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX idx_event_title_trgm ON calendar_event USING GIN (title gin_trgm_ops);
-- Supports: WHERE title ILIKE '%meeting%'
```

---

## Optimization Checklist

- [ ] `EXPLAIN (ANALYZE, BUFFERS)` reviewed
- [ ] All Seq Scans on large tables addressed with appropriate index
- [ ] Statistics up-to-date (`ANALYZE`)
- [ ] Composite index column order: equality columns → range column
- [ ] Partial indexes for common filtered subsets (e.g., `deleted_at IS NULL`)
- [ ] OFFSET pagination replaced with cursor-based
- [ ] JSONB lookups use `@>` with GIN index
- [ ] Full-text search uses `tsvector`/GIN instead of ILIKE
- [ ] Window functions used instead of self-joins for ranking/partitioning
- [ ] `VACUUM ANALYZE` scheduled for high-churn tables
- [ ] `pg_stat_statements` enabled and reviewed
