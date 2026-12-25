# XP total differs from the ledger

A job compares each account's `users.total_xp` with the sum of its `xp_ledger` rows, daily at 03:30 UTC
(`quest-engine.xp-reconciliation.cron`; `-` turns it off).

## The alert

A difference logs an `ERROR` line, `XP reconciliation found N account(s) whose total differs from the ledger`, with up
to 20 user IDs and both numbers. It also raises the counter `quest_engine_xp_reconciliation_mismatches_total` on port
9090, `/actuator/prometheus`. A run with no difference logs one `INFO` line.

Nothing delivers the alert yet. Once a host and Prometheus exist, alert on
`increase(quest_engine_xp_reconciliation_mismatches_total[1d]) > 0`. Each instance has its own counter and restarts it
at 0, so sum across instances.

## The job stopped running

A failed or missed run raises no mismatch, so also watch
`quest_engine_xp_reconciliation_last_success_timestamp_seconds`: when a comparison last finished on that instance,
whatever it found, and 0 if none has since the instance started. Once Prometheus exists, alert when no instance has
finished one for 26 hours:

```yaml
- alert: XpReconciliationStale
  expr: |
    time() - max(max_over_time(quest_engine_xp_reconciliation_last_success_timestamp_seconds[3d])) > 26 * 3600
    or absent(quest_engine_xp_reconciliation_last_success_timestamp_seconds)
  for: 15m
```

Looking back 3 days keeps a restart from raising it. It does fire on a new installation until the first run, and while
the job is turned off. Look for an exception from the scheduled task around 03:30 UTC, check the schedule setting, and
check `lock_until` for `xp-reconciliation` in the `shedlock` table.

## What to do

The job changes nothing. The ledger is the record and the total is a copy of it, so find what wrote one without the
other before correcting anything.

1. List the accounts:

   ```sql
   SELECT u.id, u.total_xp, coalesce(sum(x.amount), 0) AS ledger
   FROM users u LEFT JOIN xp_ledger x ON x.user_id = u.id
   GROUP BY u.id HAVING u.total_xp <> coalesce(sum(x.amount), 0);
   ```

2. For each, read its ledger rows by `created_at`, and the logs and any manual database work around those times.
3. Fix the cause. Then correct `users.total_xp` to the ledger sum, after a backup and with the owner's approval. Never
   edit the ledger: it refuses updates and deletes.
