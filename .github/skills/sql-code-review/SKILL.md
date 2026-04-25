---
name: sql-code-review
description: "Universal SQL code review across MySQL, PostgreSQL, SQL Server, and Oracle. Reviews for security (SQL injection), performance (missing indexes, SELECT *), code quality, and schema design. Triggers on: review my SQL, SQL code review, check this query, review this schema, SQL anti-patterns."
argument-hint: "[paste the SQL statement(s), schema definition, or stored procedure to review]"
---

# SQL Code Review

Perform a comprehensive code review of the following SQL:

```
${selection}
```

---

## Review Dimensions

### 1. Security

| Check | Anti-Pattern | Fix |
|-------|-------------|-----|
| **SQL Injection** | String concatenation in queries | Parameterized queries / prepared statements |
| **Excessive privileges** | `GRANT ALL` to application user | Grant minimum required (`SELECT`, `INSERT`, etc.) |
| **Dynamic SQL** | `EXEC('SELECT ... ' + @input)` | Use `sp_executesql` with parameters |
| **Sensitive data exposure** | Storing passwords/tokens in plain text | Hash with bcrypt/Argon2, never store plain |

```sql
-- BAD — SQL injection risk
SET @sql = 'SELECT * FROM users WHERE name = ''' + @name + '''';
EXEC(@sql);

-- GOOD — parameterized
SELECT id, email FROM users WHERE name = @name;
```

### 2. Performance

| Check | Anti-Pattern | Fix |
|-------|-------------|-----|
| **Column selection** | `SELECT *` | Explicit column list |
| **Missing index** | WHERE/JOIN on unindexed column | Add appropriate index |
| **N+1 queries** | SELECT inside loop | JOIN or subquery |
| **Function in WHERE** | `WHERE YEAR(created_at) = 2026` | Range condition: `created_at >= '2026-01-01' AND created_at < '2027-01-01'` |
| **OFFSET pagination** | `LIMIT 20 OFFSET 10000` | Cursor-based pagination |
| **Implicit conversion** | Comparing VARCHAR to INT | Ensure consistent types |
| **Non-sargable predicates** | `WHERE email LIKE '%@example%'` | Full-text search or prefix-only LIKE |

```sql
-- BAD — function on indexed column disables index
WHERE UPPER(email) = 'USER@EXAMPLE.COM'

-- GOOD — use function-based/expression index or CITEXT (PostgreSQL)
WHERE email = LOWER('USER@EXAMPLE.COM')
```

### 3. Code Quality

- **Consistency:** All SQL keywords uppercase (`SELECT`, `FROM`, `WHERE`, `JOIN`, `ON`)
- **Formatting:** Indent subqueries; align ON with JOIN
- **Naming:** `snake_case` for tables/columns; `PascalCase` for stored procedures; no reserved words as identifiers
- **No SELECT \*:** Even in subqueries — specify columns
- **Aliasing:** Use meaningful table aliases (not single letters like `a`, `b`)
- **Comments:** Complex queries and stored procedures should have comment headers

### 4. Schema Design

| Check | Concern |
|-------|---------|
| **Primary keys** | Every table should have a PK; prefer `BIGINT` identity over `INT` |
| **Foreign keys** | All FK relationships should have explicit constraints |
| **NOT NULL** | Flag nullable columns that should be non-null |
| **Data types** | Appropriate precision (DECIMAL vs FLOAT for money), VARCHAR lengths |
| **Timestamps** | Use timezone-aware types (`TIMESTAMPTZ` in PG, `DATETIMEOFFSET` in SQL Server) |
| **Normalization** | Flag obvious denormalization that creates update anomalies |
| **Missing indexes** | FK columns without indexes cause slow JOIN/DELETE |

---

## Issue Report Format

For each issue found:

```
PRIORITY: [CRITICAL | HIGH | MEDIUM | LOW]
CATEGORY: [Security | Performance | Code Quality | Schema Design]
LOCATION: [table name / procedure name / line number if applicable]

ISSUE:
[Description of the problem]

BEFORE:
[Problematic code]

AFTER:
[Corrected code]

EXPLANATION:
[Why this matters — risk, performance impact, or maintainability concern]
```

---

## Summary

End with:
1. **Issue count by severity** (Critical / High / Medium / Low)
2. **Top 3 most impactful fixes** to address first
3. **Overall assessment:** PASS / NEEDS WORK / FAIL
