#!/usr/bin/env bash
# Proves a local backup can be restored: backs up, restores into a separate database,
# then compares every table by row count and checksum. Cleans up after itself.
set -euo pipefail
cd "$(dirname "$0")/../.."
target=questengine_restore_test
backup="backups/restore-test.dump"
psql_db() { docker compose exec -T db sh -c "psql -U \"\$POSTGRES_USER\" -d \"$1\" -v ON_ERROR_STOP=1 -qAt"; }
live=$(docker compose exec -T db sh -c 'echo "$POSTGRES_DB"' < /dev/null)
cleanup() {
  echo "DROP SCHEMA IF EXISTS restore_test CASCADE;" | psql_db "$live"
  echo "DROP DATABASE IF EXISTS $target;" | psql_db postgres
  rm -f "$backup"
}
trap cleanup EXIT

# Marker rows make the test meaningful before any feature table exists.
psql_db "$live" <<'SQL'
DROP SCHEMA IF EXISTS restore_test CASCADE;
CREATE SCHEMA restore_test;
CREATE TABLE restore_test.marker (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), note text NOT NULL, at timestamptz DEFAULT now());
INSERT INTO restore_test.marker (note) SELECT 'row ' || n || ' – नमस्ते' FROM generate_series(1, 1000) n;
SQL

# One line per table: name, row count, checksum of all rows.
fingerprint() {
  psql_db "$1" <<'SQL'
SELECT format('SELECT %L, count(*), md5(coalesce(string_agg(t::text, chr(10) ORDER BY t::text), '''')) FROM %I.%I t;',
              schemaname || '.' || tablename, schemaname, tablename)
FROM pg_tables WHERE schemaname NOT IN ('pg_catalog', 'information_schema') ORDER BY 1
\gexec
SQL
}

started=$(date +%s)
# The running app writes now and then, its scheduler every few seconds. A backup taken meanwhile would differ from the
# live database for that reason alone, so it is taken again until nothing changed around it.
for try in 1 2 3 4 5; do
  before=$(fingerprint "$live")
  scripts/db/backup.sh "$backup"
  [ "$before" != "$(fingerprint "$live")" ] || break
  [ "$try" != 5 ] || { echo "RESTORE TEST FAILED: the live database changed during every backup." >&2; exit 1; }
done
scripts/db/restore.sh "$backup" "$target" --overwrite
after=$(fingerprint "$target")
echo; echo "table | rows | checksum (restored copy)"; echo "$after"; echo
if [ "$before" != "$after" ] || ! grep -q '^restore_test.marker|1000|' <<<"$after"; then
  echo "RESTORE TEST FAILED. Live database:" >&2; echo "$before" >&2; exit 1
fi
echo "RESTORE TEST PASSED: every table matches, in $(( $(date +%s) - started )) seconds."
