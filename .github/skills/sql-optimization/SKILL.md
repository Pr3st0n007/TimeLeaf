---
name: sql-optimization
description: "Universal SQL performance optimization across MySQL, PostgreSQL, SQL Server, and Oracle. Analyzes slow queries, recommends indexes, rewrites inefficient patterns, and implements cursor-based pagination. Triggers on: optimize this SQL query, slow SQL, missing index, query optimization, SQL performance, speed up query."
argument-hint: "[paste the slow SQL query and optionally the table schema / row counts]"
---

# SQL Performance Optimization

Analyze and optimize the following SQL for performance:

```
${selection}
```

---

## Optimization Framework

### Step 1: Understand the Query Pattern

Classify the query type before optimizing:
- **Point lookup:** `WHERE id = $1` → B-tree index on PK/unique column
- **Range scan:** `WHERE created_at BETWEEN ...` → B-tree index on range column
- **Multi-filter:** Multiple WHERE conditions → composite index (selectivity order)
- **Aggregation:** `GROUP BY` → covering index including group key + aggregated columns
- **Full-text:** `LIKE '%term%'` → full-text index (GIN/tsvector in PG, FULLTEXT in MySQL)
- **Pagination:** `LIMIT/OFFSET` → cursor-based pagination

---

## Common Anti-Patterns and Fixes

### AP1: Functions/Expressions on Indexed Columns

```sql
-- BAD — function wrapping disables index
WHERE YEAR(created_at) = 2026
WHERE UPPER(email) = 'USER@EXAMPLE.COM'
WHERE DATE(updated_at) = CURDATE()

-- GOOD — range conditions use the index
WHERE created_at >= '2026-01-01' AND created_at < '2027-01-01'
WHERE email = LOWER('USER@EXAMPLE.COM')  -- or use expression index
WHERE updated_at >= CURDATE() AND updated_at < CURDATE() + INTERVAL 1 DAY
```

### AP2: IN Subquery vs JOIN

```sql
-- BAD — correlated subquery executes once per row
SELECT * FROM orders
WHERE user_id IN (SELECT id FROM users WHERE country = 'DE');

-- GOOD — JOIN is more efficient and transparent
SELECT o.*
FROM orders o
INNER JOIN users u ON u.id = o.user_id
WHERE u.country = 'DE';
```

### AP3: SELECT * (Avoid Always)

```sql
-- BAD — transfers unnecessary columns, prevents index-only scans
SELECT * FROM calendar_event WHERE user_id = $1;

-- GOOD — explicit columns, enables covering index
SELECT id, title, start_at, end_at
FROM calendar_event
WHERE user_id = $1 AND deleted_at IS NULL;
```

### AP4: OFFSET Pagination on Large Tables

```sql
-- BAD — reads and discards 10,000 rows each time
SELECT id, title FROM calendar_event
ORDER BY id LIMIT 20 OFFSET 10000;

-- GOOD — cursor-based pagination, O(log n)
SELECT id, title, start_at
FROM calendar_event
WHERE id > $1   -- last_seen_id from previous page
  AND user_id = $2
  AND deleted_at IS NULL
ORDER BY id
LIMIT 20;
```

### AP5: N+1 Queries

```sql
-- BAD — executes 1 + N queries
-- Application loop:
-- SELECT * FROM users WHERE active = 1
-- for each user: SELECT * FROM orders WHERE user_id = ?

-- GOOD — single JOIN
SELECT u.id, u.name, COUNT(o.id) AS order_count
FROM users u
LEFT JOIN orders o ON o.user_id = u.id AND o.status != 'cancelled'
WHERE u.active = 1
GROUP BY u.id, u.name;
```

### AP6: Filtering AFTER Join (vs BEFORE)

```sql
-- BAD — joins all rows, then filters
SELECT u.name, o.total
FROM users u
JOIN orders o ON o.user_id = u.id
WHERE o.created_at > '2026-01-01' AND u.country = 'DE';

-- GOOD — filter before joining with derived tables/CTEs on large datasets
WITH recent_orders AS (
  SELECT user_id, total FROM orders
  WHERE created_at > '2026-01-01'
)
SELECT u.name, o.total
FROM users u
JOIN recent_orders o ON o.user_id = u.id
WHERE u.country = 'DE';
```

### AP7: Conditional Aggregation (Replace Multiple Queries)

```sql
-- BAD — 3 separate scans
SELECT COUNT(*) FROM orders WHERE status = 'pending';
SELECT COUNT(*) FROM orders WHERE status = 'completed';
SELECT SUM(total) FROM orders WHERE status = 'completed';

-- GOOD — single scan
SELECT
  COUNT(*) FILTER (WHERE status = 'pending')            AS pending_count,
  COUNT(*) FILTER (WHERE status = 'completed')          AS completed_count,
  SUM(total) FILTER (WHERE status = 'completed')        AS completed_revenue
FROM orders;
```

---

## Index Strategy Guide

### Composite Index Column Order
1. **Equality** conditions (`=`) first — most selective column first within equality group
2. **Range** conditions (`>`, `<`, `BETWEEN`, `LIKE 'prefix%'`) last

```sql
-- Query: WHERE user_id = $1 AND status = 'active' AND created_at > $2
CREATE INDEX idx_event_user_status_date
  ON calendar_event (user_id, status, created_at)
  WHERE deleted_at IS NULL;  -- partial index for active rows only
```

### Covering Index (Index-Only Scan)
Include all SELECT columns in the index to avoid heap fetches:

```sql
-- Query: SELECT id, title FROM event WHERE user_id = $1 ORDER BY start_at
CREATE INDEX idx_event_covering
  ON calendar_event (user_id, start_at) INCLUDE (id, title);
```

### Batch Inserts (Replace Single-Row Inserts in Loops)

```sql
-- BAD — 1000 round-trips
for each row: INSERT INTO log (user_id, action) VALUES ($1, $2);

-- GOOD — single statement
INSERT INTO log (user_id, action) VALUES
  ($1, $2), ($3, $4), ($5, $6), ...;  -- up to ~1000 rows per statement
```

### Temporary Tables for Complex Multi-Step Operations

```sql
-- Store intermediate result for reuse in multiple subsequent queries
CREATE TEMP TABLE tmp_active_users AS
SELECT id, email FROM users WHERE active = 1 AND created_at > '2026-01-01';

CREATE INDEX ON tmp_active_users (id);

-- Use in multiple joins
SELECT * FROM orders o JOIN tmp_active_users u ON u.id = o.user_id;
SELECT * FROM subscriptions s JOIN tmp_active_users u ON u.id = s.user_id;
```

---

## Optimization Checklist

- [ ] No functions/expressions wrapping indexed columns in WHERE
- [ ] `SELECT *` replaced with explicit column list
- [ ] `OFFSET` pagination replaced with cursor-based
- [ ] IN subqueries replaced with JOINs
- [ ] N+1 patterns replaced with single JOIN/aggregation
- [ ] Composite index column order: equality → range
- [ ] Partial index for commonly filtered subsets
- [ ] Covering index for high-frequency queries
- [ ] Batch INSERT for bulk operations
- [ ] Temporary tables for complex multi-step analytics
- [ ] `EXPLAIN` / `EXPLAIN ANALYZE` reviewed
- [ ] Statistics updated (`ANALYZE` / `UPDATE STATISTICS`)
