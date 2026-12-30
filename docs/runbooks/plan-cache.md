# Shared plan cache

Generated plans that users agreed to share answer the same request from others. An entry is `ACTIVE`, `REPORTED` (not
served, waiting for a decision) or `WITHDRAWN` (not served, its plan erased). No screen or endpoint manages entries yet,
so an operator uses the SQL below.

Each statement is complete: it changes the entry and writes the log together. Run it as written, with the entry's ID in
place of `ENTRY-ID`, using `psql` on the environment's database. On the local stack:
`docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'`

## Find reported entries

A first report logs a `WARN` line, `Plan cache entry <ID> was reported`. Nothing delivers it yet, so run this daily while
sharing is on:

```sql
SELECT p.id, p.topic, p.starting_level, p.language, p.cost, p.expires_at, max(e.created_at) AS last_report,
       count(*) AS reports
FROM plan_cache p JOIN cache_events e ON e.entry_id = p.id AND e.kind = 'REPORTED'
WHERE p.state = 'REPORTED'
GROUP BY p.id ORDER BY last_report;
```

If a user names their roadmap instead, find its entry:

```sql
SELECT DISTINCT entry_id FROM cache_events WHERE roadmap_id = 'ROADMAP-ID';
```

## Read the plan

```sql
SELECT jsonb_pretty(blueprint) FROM plan_cache WHERE id = 'ENTRY-ID';
```

Look for wrong or unsafe advice, bad links, and anything that names or describes a person. When in doubt, withdraw. Do
not look up who shared or reported it: the decision is about the plan.

## Restore

The entry is served again until it expires. The same copy cannot report it twice, but any other copy can.

```sql
WITH changed AS (
    UPDATE plan_cache SET state = 'ACTIVE', updated_at = now()
    WHERE id = 'ENTRY-ID' AND state = 'REPORTED'
    RETURNING *
)
INSERT INTO cache_events (entry_id, kind, model, generator_version, validation_version, safety_version)
SELECT id, 'RESTORED', model, generator_version, validation_version, safety_version FROM changed
RETURNING entry_id, kind;
```

## Withdraw

This erases the plan and cannot be undone. It works on an active entry too. The row stays until it expires, so that the
same request cannot be shared again before then.

```sql
WITH changed AS (
    UPDATE plan_cache SET state = 'WITHDRAWN', blueprint = NULL, updated_at = now()
    WHERE id = 'ENTRY-ID' AND state <> 'WITHDRAWN'
    RETURNING *
)
INSERT INTO cache_events (entry_id, kind, reason, model, generator_version, validation_version, safety_version)
SELECT id, 'WITHDRAWN', 'OPERATOR', model, generator_version, validation_version, safety_version FROM changed
RETURNING entry_id, kind;
```

Both return one row. No row means that nothing changed: the ID is wrong, the entry has expired or its sharer left, or it
was already decided.

- Never delete the row instead. That lets the same plan be shared again.
- Copies that users already have stay, also those that are still previews. Withdrawing does not reach them.

## History of an entry

```sql
SELECT created_at, kind, reason, model, generator_version, validation_version, safety_version
FROM cache_events WHERE entry_id = 'ENTRY-ID' ORDER BY created_at;
```

`roadmap_id` in the log is empty once the copy was a preview that its user rejected or let expire. The log outlives the
entry. It holds no topic, so note the topic before an entry expires if you need it.

## Turn the cache off

Set `QUESTENGINE_PLANCACHE_ENABLED=false` on every backend instance and restart them. Nothing is shared or served from
then on. Reports, opting out, the SQL above and the daily clean-up (04:15 UTC) still work. It is off by default, and
nothing is shared without an approved privacy policy either.

To retire every plan of a bad model or generator, change its version: entries of other versions are never served.

## After restoring a backup

A backup brings back entries that were withdrawn, reported or removed after it was taken. Keep the cache off until those
decisions are repeated.
