# 0038. Placement credit is self-confirmed, limited and worth nothing

## Context

Learners who already know a prerequisite should not repeat it, without being paid for it (decision C3).

## Decision

- Only nodes with a placement question in a curated version can be credited, when the declared level reaches the
  question and every prerequisite is confirmed too. A required goal never can. Manual roadmaps have none.
- Credit is applied first; then nodes with no unmet prerequisite are AVAILABLE and the rest LOCKED.
- A credited node has no progress row and is shown as `CREDITED`. It awards no XP, activity or completion bonus.

**Differs from the plans:** `CREDITED` is a state only in the API, and `GET /api/roadmaps/{id}` adds `placement`.

## Consequences

1.8 must refuse transitions on credited nodes. 1.9 must decide what a tier of only credited nodes earns.

## Source

Project plan §4.3.1, §6.2, §8; implementation plan 1.7.3, 1.7.4.
