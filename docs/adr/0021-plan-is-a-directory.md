# ADR-0021 — A plan is a directory under the work root, not a database row

## Status

Accepted

## Context

A plan must survive between requests and between restarts. The skeleton ships H2 +
Panache, and the obvious place would be a `plan` table with `boundaries` and `labels`
columns or child rows.

## Decision

A plan is a **directory** under the configured work root
(`{longplaysplitter.work.root}/plans/{planId}/`), holding `plan.json` plus the uploaded source,
the peaks cache and the output folder. The database keeps only users and API keys —
exactly the split musocratia settled in ADR-0020.

The plan document is written atomically (temp file in the same dir, then `ATOMIC_MOVE`).

## Consequences

- The whole state of a plan is one JSON document — inspectable, backup-able, deletable
  as a directory. No ORM, no migrations, no joins.
- No referential integrity to enforce: a deleted directory *is* a deleted plan.
- Plan discovery is a directory listing of the plans root; there is no index — the
  number of plans is small (one per album).
- A plan document has a **version field** so a future shape change can be read by a
  migration path instead of crashing.
- The work root is config (`Long Play Splitter.work.root`) and fail-fast: the app refuses to boot
  if it is not a writable directory (same discipline as musocratia's `MusicRoot`).
