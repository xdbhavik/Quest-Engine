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
