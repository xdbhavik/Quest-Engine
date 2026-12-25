# 0041. XP is an append-only ledger, and the total is a cached sum

This replaces the statement in [0040](0040-progress-engine.md) that XP is not awarded yet.

## Context

XP must be awarded once however often a request is repeated, must never be taken back by reopening, and its total must
be checkable (project plan, sections 5.2, 6.4 and 9.1; decisions C7 and C8).

## Decision

- `xp_ledger` holds one row for each award, with the user, enrollment, node, reason (`NODE`, `TIER`, `ROADMAP`),
  `award_key`, amount and time. The unique key `(enrollment_id, reason, award_key)` decides "once"; `award_key` is the
  node key, tier number or roadmap ID.
- Triggers refuse `UPDATE` and `TRUNCATE`, and `DELETE` unless the transaction-local `quest_engine.deleting_user` names
  the row's user. That is the path for account deletion (4.7). No foreign key cascades.
- Awards are written in the completion transaction, under its locks. Only amounts actually inserted reach
  `users.total_xp` and the day's `xp_earned`.
- A node earns the pinned version's `xp_value`, and only on its first completion. A tier pays 50 when every
  non-credited node in it is completed; a tier that is wholly credited pays nothing. A completion that leaves the
  enrollment completed pays 200. Amounts are copied into the rows.
- A new enrollment in the same roadmap earns again.
- The level, `floor(sqrt(total_xp / 100)) + 1`, is worked out on read in whole numbers.
- A daily ShedLock job compares every total with its ledger in one statement. A difference is logged as `ERROR` and
  counted; nothing is repaired.

**Differs from the plans:** `award_key` is not in the data model, the ledger has no `updated_at`, `TRUNCATE` is blocked
too, and `/me` gains `xp`.

## Consequences

No XP is backfilled for nodes completed before this. Tier bonuses are keyed by tier number, so a version migration that
renumbers tiers (3.4) must handle it. Earning again by re-enrolling is left to the abuse review (project plan,
section 15). The alert itself needs a host and Prometheus: until then the log line and the counter are all there is, so
that part of 1.9.5 stays open. ShedLock is a new library, named by both plans; its 6.x line matches Spring Boot 3.5.

## Source

Project plan §3, §5.2, §6.4, §8, §9.1, §13; implementation plan 1.9.1 to 1.9.5, C7, C8.
