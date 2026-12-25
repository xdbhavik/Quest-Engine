# 0040. Progress changes under two locks, and each effect happens once

## Context

Completing, reopening and ticking must stay correct when requests are repeated or arrive together (project plan,
sections 6.2 and 6.4), and XP (1.9) must later join the same transaction.

## Decision

- Every action locks the user row, then the enrollment row. A refusal writes nothing. A real change raises
  `progress_revision` once; a replay does not.
- The allowed moves are a pure function (`Transitions`). Anything else is 409 with `details.state` (`CREDITED` for a
  credited node) or, for an abandoned or paused enrollment, `details.status`. A completed enrollment stays workable.
- Completing a completed node succeeds and does nothing. The other actions are not repeatable.
- After completing or reopening, only direct successors are settled: locked and available ones follow their
  prerequisites, started and completed ones keep their state and are flagged.
- An abandoned or reopened node is available if its prerequisites hold and locked otherwise (decision C4).
- `counted_on` keeps the learner's local date of the first completion or tick, so nothing counts twice.
  `daily_activity_log.tasks_completed` counts nodes of any length; a task of 5 minutes or more qualifies the day.
- The enrollment is completed while every required goal is completed or credited. Reopening a goal is refused with 409
  and `enrollmentId` if a newer enrollment of the roadmap is live.
- Items can be ticked on any node that is neither locked nor credited. Checklists never block completion.
- XP is not awarded yet. `ProgressService.complete` works out successors and status first and marks where 1.9 goes.

**Differs from the plans:** abandoning can give LOCKED where 1.8.1 says AVAILABLE, reopening a goal can be refused, and
`counted_on` and a nullable `done_at` are not in the data model.

## Consequences

1.9 does not backfill XP for nodes completed before it (nothing is deployed). 1.10 can work out today's minutes from
`counted_on` and the estimates, without counting a node and its items twice.

## Source

Project plan §6.2, §6.4, §8, §9.2; implementation plan 1.8.1 to 1.8.7, C4, C6, C11.
