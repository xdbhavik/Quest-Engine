# 0027. Roadmaps are owner-only, and deletion hides them

## Context

Sharing opens in Phase 4, and enrollments (1.7) will pin versions of roadmaps their owner may delete.

## Decision

- New roadmaps are PRIVATE. All three tiers are stored and returned, none can be set, and every read is owner-only.
- A missing, someone else's and a deleted roadmap give the same 404. Admins get no bypass.
- Delete sets `deleted_at`. Versions stay stored.

## Consequences

Enrollments must read pinned versions through the enrollment, and enrolling must lock the roadmap and refuse a deleted
one (1.7). `deleted_at` and the `sort_order` columns are additions to the plan's data model.

## Source

Project plan §10, §11; implementation plan 1.4.4, 1.4.8.
