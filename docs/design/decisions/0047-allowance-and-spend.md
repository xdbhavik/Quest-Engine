# 0047: Allowance, usage and the spend limit

Accepted 2026-12-29 (package 2.3). Builds on [0045](0045-generation-jobs.md).

## Context

A model call costs money. The project plan asks for a monthly allowance per user, a record of what every attempt used,
token limits, a spend limit and a rate limit (§7, §10, §15). Neither plan gives the unit, the amounts or an endpoint.

## Decisions

- **Unit.** One successful job, counted per user, model and UTC calendar month. A new month is a new `ai_allowances`
  row. Limits and prices are settings, so changing them needs a restart and no migration.
- **Reserve** in the transaction that creates the job: a repeated request charges nothing; a conditional update raises
  `reserved` only under the limit. A refusal rolls the job back: 429 `ALLOWANCE_EXHAUSTED` with the reset time.
- **Settle** in the transaction that makes the job final: success uses the unit; failure, timeout, a last expired lease
  and shutdown give it back; a requeue keeps it. A job is settled in the month it was reserved in.
- **One job per transaction** in the sweeper, so no transaction holds two allowances and one bad row holds up no other.
- **Usage.** `ai_usage` gets a row when an attempt is claimed, at the most it may cost, marked estimated. Reported
  tokens replace that. A killed worker therefore leaves a row. An attempt that was claimed and never began is deleted.
- **Caps.** The job's token limits are divided by the attempt limit. An attempt is counted at the higher of its maximum
  cost when queued and when claimed.
- **Spend limit.** One limit for all users per UTC day: today's recorded cost plus what every open job may still cost.
  The check runs last in the submit transaction under an advisory lock. Refusal: 503 `GENERATION_UNAVAILABLE`.
- **Rate limit.** Separate from the allowance, called before any transaction: 5 an hour per user and 20 per address
  (was 5, since one address can be a school). The user is counted first, so one user cannot use up a shared address.
- **Remaining allowance.** `GET /api/me/allowance` returns limit, used, reserved, remaining and reset time. Neither
  plan lists this endpoint; 2.11.4 needs it.
- **No refund** for a preview that is rejected or expires, and no cancel button: the money is already spent.
- **Lock order.** Submit: user, job, allowance, spend lock. Finish and sweep: job, user, roadmap, usage, allowance. An
  existing job is never locked after a user, roadmap or allowance.

The model name, prices ($3 and $15 per million tokens), job limits (30,000 in, 48,000 out), 10 plans a month and $5 a
day are **placeholders**.

## What later packages must do

- **2.4:** choose the model and real prices. Make each call with `AiModels.capsPerAttempt`, turn off the client
  library's own retries, and call `AiUsage.report` as soon as the model answers, before validating. The spend limit
  holds only if the caps are enforced.
- **2.5:** any model call it makes needs a usage row and counts against the caps.
- **2.6:** call `GenerationRateLimit.check` first, and look in the cache before creating a job.
- **4.7.4:** account deletion removes jobs, allowances and usage itself (no cascade). Keep the day's cost in an
  anonymous total, or deleting an account frees today's spend limit.

## Consequences

A job reserves up to $0.81 with the placeholders, so $5 a day covers about six open jobs. A corrupted counter leaves its
job unfinished, counting towards the spend limit and logging an error at every sweep until someone repairs it. Jobs
still queued across a restart count at the old maximum until claimed. Nothing alerts an operator beyond log lines.
V14 and V15 refuse a database that already has jobs; no production database has any.

## Source

Project plan §7, §10, §15; implementation plan 2.3; conflict C17.
