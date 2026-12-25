# 0042. The daily queue is worked out on read, within one budget

## Context

A learner sees one ranked list for the day that fits their budget (project plan, section 6.3). Neither plan records time
spent.

## Decision

- **Eligible:** available and started nodes of active enrollments. A started node flagged `prerequisite_reopened` stays.
- **Minutes left:** the pinned estimate less the ticked items, at least 1. Completed and credited nodes take none.
  Pacing (0039) counts the same, so ticking items now improves the shortfall and the finish date.
- **Score:** `3 x weight + 2 x urgency + 1 if started`. The weight is the critical path on minutes left, per enrollment
  (0023). Urgency is the minutes required over the minutes to the target date, capped at 1: 0 without a date, 1 past it
  (C13). It assumes the lower of the enrollment's and the account's daily minutes.
- **Order:** score to six decimals, highest first; then fewer minutes left, node key and enrollment ID.
- **Fill:** one account budget across all enrollments (C2). Each ranked node is taken if it fits and skipped if not. If
  minutes remain, the highest skipped node is a partial session, listed last.
- **Spent today:** nodes and items with today's `counted_on`, in enrollments of any status. A node and its items are
  worth its estimate at most: items count on the day first ticked, completion counts the rest. Unticking and reopening
  give nothing back.
- **Read:** on each request, in one read-only `REPEATABLE_READ` transaction, without locks. Nothing is stored.
- **Empty:** `NO_ELIGIBLE_WORK` is said before `BUDGET_SPENT`. One enrollment's view filters the same queue and adds
  `NOT_IN_TODAYS_QUEUE` when it has work and other work took the minutes.

## Consequences

- A large top node can be passed over day after day while smaller work fits. §6.3 prefers work that fits.
- A partial session with nothing ticked uses no budget, so the same work is offered again. The screen (1.11) must say
  so.
- Each read loads every active enrollment's version that has open work. `scripts/ci/check-enrollments.sh` times it over
  five enrollments of 200 nodes against the 300 ms p95 of 1.12.6.

**Differs from the plans:** the third empty reason, and the change to 1.7's pacing.

## Source

Project plan §6.3, §12; implementation plan 1.10.1 to 1.10.6, C2, C13.
