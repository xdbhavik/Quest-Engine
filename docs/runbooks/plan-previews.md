# Plan previews

A plan that a user asked for waits as a preview until they accept or reject it, or until its time is up (7 days,
`quest-engine.preview.lifetime`). How it works is in [record 0052](../design/decisions/0052-preview-and-acceptance.md).

## Clean-up

At five past every hour (UTC, `quest-engine.preview.cleanup-cron`; `"-"` turns it off) one instance deletes the plans
whose time is up and logs `Deleted <n> previews that were not accepted in time`. If it does not run nothing breaks: such a
plan cannot be accepted, and only takes up space.

An `ERROR` line `Could not delete the preview of job <ID>` means that one was left. It is tried again every hour, and
the others are not held up. Find what is waiting:

```sql
SELECT id, preview_expires_at FROM generation_jobs
WHERE preview_state = 'OPEN' AND preview_expires_at < now() - interval '2 hours' ORDER BY preview_expires_at;
```

Do not delete the roadmap by hand: the job points to it. Find the cause of the error first.

## Measures

On the private metrics port, for each instance:

| Metric | Labels | Meaning |
| --- | --- | --- |
| `quest_engine_plan_preview_time_seconds` | `source` | From asking to the preview; buckets give p50 and p95 |
| `quest_engine_plan_preview_decisions_total` | `source`, `decision` | Previews accepted, rejected or expired |

`source` is `CURATED` (the catalog), `CACHED` (a shared plan) or `GENERATED`. A repeated request for a shared or new plan
is not counted again. A catalog match stores nothing, so each repeat of it counts as another `CURATED` sample.

The database has the same for each plan, with IDs and times only. How many plans were started, and how many got to a first
completed node:

```sql
SELECT source, count(*) AS offered, count(accepted_at) AS accepted, count(first_completed_at) AS first_completed,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM preview_at - submitted_at)) AS median_wait_seconds
FROM plan_outcomes GROUP BY source ORDER BY source;
```

For `CURATED` only plans that were started are listed, so it has no wait and `offered` equals `accepted`. Jobs that made no
plan are not listed at all. For a plan about health, ticking the disclaimer counts as the first completed node.

## A new safety policy

Open previews judged under the old version are no longer shown or accepted, and the user is told that they are outdated.
They expire as usual. Putting the old policy back brings them back.
