<!-- cheatsheet-source: 887834fd5494 -->

## Definitions

- **Index** — extra structure holding chosen column values in searchable order, with references back to table rows.
- **Full table scan** — reading row after row, checking the predicate on each.
- **B-tree / B+tree** — keeps keys sorted; the common relational index for equality and ranges.
- **Composite index** — several columns, ordered by the first, then the next.
- **Selectivity** — how small a part of the table a predicate keeps.
- **Covering index** — contains all columns the query needs.

## How it works

- **Lookup** — search index keys, then fetch matching table rows.
- **Speeds up** — `WHERE`, `JOIN`, `ORDER BY`, `GROUP BY`, uniqueness checks.
- **Leftmost prefix** (many engines) — `(tenant_id, status, created_at)`: good for `tenant_id`, better with `status`, then a `created_at` range; `created_at` alone matches weakly.
- **Writes** — `INSERT`, `UPDATE`, `DELETE` must also maintain each affected index.
- **MVCC** — index gives candidate rows; visibility is still checked.
- **Tuning** — slow query, execution plan, narrowest useful index, re-measure.

## Traps and interview questions

- **Does an index always speed up a query?** — no: when most rows are returned, a scan can be cheaper.
- **Why is a boolean index often weak?** — low selectivity: `active = true` for 95% of users still fetches most rows.
- **Index every column?** — no: wasted storage, slower writes.
- **Does composite column order matter?** — yes: sorted left to right; leading columns determine searchability.
- **Why is an existing index ignored?** — the optimizer estimates a scan is cheaper (statistics, large result).
- **When is the table row not read?** — possibly with a covering index: `(customer_id, created_at, total)` for `SELECT created_at, total ... WHERE customer_id = ? ORDER BY created_at`.
- **Unique constraint vs index?** — in many databases a unique index backs the constraint.
- **Why B-tree over hash?** — ranges and ordering.
