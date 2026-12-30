# 0052: A preview is a hidden roadmap, and accepting it starts one run

Accepted 2026-12-30 (package 2.6). Builds on [0037](0037-enrollment-and-progress.md),
[0045](0045-generation-jobs.md), [0046](0046-plan-cache-and-policy.md), [0047](0047-allowance-and-spend.md) and
[0051](0051-safety-review.md).

## Context

A generated plan must be seen before it becomes a quest, and accepting it must start exactly one (§7). Until now a
finished job left an ordinary roadmap, and nothing asked for a plan.

## Decisions

- **Hidden roadmap.** `roadmaps.preview` hides it from every roadmap endpoint, its owner included. The one exception is
  the report of a shared plan, so nobody has to accept a plan to report it. The state is on the job: open, accepted,
  rejected or expired.
- **Asking.** `POST /api/roadmaps/generate` counts the rate limit, then in one transaction locks the user and looks for a
  repeat, the catalog, a shared plan and last makes a job. The catalog works while generation is off; the rest answers
  503. The options `templateDeclined` and `newPlan` skip the catalog and the shared cache. The same key with any other
  content or option is refused.
- **A shared plan is a finished job** with no attempt, allowance or usage, so repeating, accepting and expiring work the
  same for it. It does not count towards the limits on own keys. A catalog match stores nothing.
- **The schedule** is kept beside the request and no model sees it. The values sent on accepting count, and a value left
  out means none. A past date is refused and the preview stays open.
- **Accepting** locks the job, the user, the roadmap and then writes the enrollment, all in one transaction. A repeat
  gets the same enrollment, even after it was abandoned. Enrolling and accepting share one start method.
- **The health notice** is copied to the enrollment and stays on it. A later run of the same roadmap keeps it.
- **Seven days** (a placeholder), by the database's clock. The hourly clean-up only deletes; an expired plan is refused
  before it runs. Rejecting or expiring deletes the hidden roadmap for good. The job row stays, and so does the unit
  of allowance, because the money was spent. A plan that was shared stays in the cache.
- **Outdated.** A plan judged under another safety version, or while no policy is in force, is not shown or accepted. This
  is worked out on read, so it can come back. It can still be rejected.
- **Measuring.** Time to preview by source, a counter for each decision, and the view `plan_outcomes` with the first
  completed node, which comes from the XP ledger and so ignores reopening. See the
  [runbook](../../runbooks/plan-previews.md).
- **Logs.** Spring wrote refused bodies at DEBUG and TRACE, so those two loggers stay at INFO in `application.yml`.

## Where this differs from the sources

- §11 answers generation with 202 and a job. A catalog match has no job, so it answers 200 with the roadmap.
- Neither plan lists `GET /api/jobs/{id}/preview`. In the job itself the plan would also go through the event stream.
- §4.1 and §7 call the cache private; [0031](0031-shared-generation-cache.md) replaced that.
- The implementation plan locks the user first and 0045 the job first. Job, user, roadmap, enrollment meets both, as no
  code locks a user and then an existing job.
- [0027](0027-roadmap-access-and-delete.md) only hides deleted roadmaps. Previews are deleted outright, as nobody ever
  started them.

## What later packages must do

- **2.7:** use the same state, expiry, rejection and safety check. Accepting refuses every kind of job but `GENERATE`, so
  add the others there. `preview` hides a whole roadmap, so a candidate version of a live one must be kept apart.
- **2.9c:** add the island or skill to `QuestStarts` and to the enroll and accept bodies.
- **2.11:** the screens. Show `healthNotice`, the disclaimer, the time shortfall and that links are not verified.

## Limits

- No real plan was ever previewed: every success was proven with fake models and a made-up policy.
- After a rejection or expiry the topic and wishes stay in the job's input, with the account's other data.
- A new query on `roadmaps` can forget `preview`. A test sweeps today's endpoints and fails when one is added.
- For a health plan, ticking the disclaimer counts as the first completed node.
- The health notice is on the quest (the enrollment), not on the roadmap: `GET /api/roadmaps/{id}` shows an accepted health
  plan without it, and a draft save can delete the disclaimer node. 2.11 must show the notice with such a roadmap, which
  needs it on the roadmap or its version.
