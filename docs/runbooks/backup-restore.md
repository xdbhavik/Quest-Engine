# Backup and restore

## Managed databases

Not provisioned yet. For each environment:

1. Turn on automatic daily backups, encrypted at rest.
2. Turn on point-in-time recovery if the provider has it. Without it, up to a day of data can be lost.
3. Choose a retention period. The plan gives none until package 4.7. 14 days is a reasonable start.
4. Alert when a backup fails or none has finished in 26 hours.
5. Limit who can delete backups, separately from who can deploy.

### Restore test

Do this once before relying on the backups, then every three months and after a major PostgreSQL upgrade.

1. Restore the latest backup into a **new** instance. Never restore over the running one.
2. Compare table row counts with the source, allowing for writes since the backup.
3. Point a staging backend at the new instance, and check that it starts and `/api/health` returns `UP`.
4. Record the result in the log below, then delete the new instance. It holds real user data.

### Restore in an incident

1. Decide the restore point, and tell the team that later writes will be lost.
2. Stop the backend, so nothing more is written.
3. Restore into a new instance and check it as above.
4. Before any traffic returns, run `DELETE FROM spring_session;` on the new instance. A backup can bring back
   sessions that were signed out after it was taken. Everyone signs in again.
5. Change `DATABASE_URL` to the new instance and start the backend.
6. Keep the damaged instance until the cause is understood.

## Local database

The stack must be running. On Windows, use Git Bash.

| Task | Command |
| --- | --- |
| Back up | `scripts/db/backup.sh` |
| Restore into the separate database `questengine_restore` | `scripts/db/restore.sh backups/<file>.dump` |
| Replace the live local database | `scripts/db/restore.sh backups/<file>.dump questengine --overwrite` |
| Test the whole cycle | `scripts/db/restore-test.sh` |

- `restore.sh` refuses to replace an existing database without `--overwrite`. It restores beside the target first, so a
  bad backup leaves existing data alone.
- Before replacing the live database, run `docker compose stop backend`. Before `docker compose start backend`, clear
  the restored sessions:
  `docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "DELETE FROM spring_session"'`
- `restore-test.sh` adds 1,000 marker rows, backs up, restores into a separate database and compares every table by row
  count and checksum. Then it removes what it added. Run it while nobody is using the stack, or rows written meanwhile
  make the comparison fail.
- Backups are saved in `backups/`, which Git ignores. They contain all user data, so do not share them.

## Restore test log

| Date | Environment | Result | Time |
| --- | --- | --- | --- |
| 2026-12-24 | Local Docker, PostgreSQL 17 | Passed: 2 tables and 1,001 rows matched | 3 seconds |
