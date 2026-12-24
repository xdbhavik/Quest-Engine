#!/usr/bin/env bash
# Restores a backup into the local PostgreSQL container.
# Usage: scripts/db/restore.sh <backup file> [target database] [--overwrite]
# The target defaults to questengine_restore. An existing database, the live one
# included, is replaced only with --overwrite, and only after the restore succeeds.
set -euo pipefail
cd "$(dirname "$0")/../.."
overwrite=false; args=()
for arg in "$@"; do
  if [ "$arg" = --overwrite ]; then overwrite=true; else args+=("$arg"); fi
done
file="${args[0]:?usage: restore.sh <backup file> [target database] [--overwrite]}"
target="${args[1]:-questengine_restore}"
[ -s "$file" ] || { echo "Backup file is missing or empty: $file" >&2; exit 1; }
[[ "$target" =~ ^[a-z][a-z0-9_]{0,40}$ ]] || { echo "Invalid database name: $target" >&2; exit 1; }
case "$target" in postgres|template0|template1) echo "Refusing to replace the system database $target." >&2; exit 1;; esac

in_db() { docker compose exec -T db sh -c "$1"; }
sql() { in_db "psql -U \"\$POSTGRES_USER\" -d postgres -v ON_ERROR_STOP=1 -qAt -c \"$1\"" < /dev/null; }

exists=$(sql "SELECT count(*) FROM pg_database WHERE datname = '$target'")
if [ "$exists" = 1 ] && [ "$overwrite" = false ]; then
  echo "Database $target already exists. Add --overwrite to replace it." >&2; exit 1
fi

# Restore beside the target first, so a bad backup never touches existing data.
incoming="${target}_incoming"
sql "DROP DATABASE IF EXISTS $incoming"
sql "CREATE DATABASE $incoming"
trap 'sql "DROP DATABASE IF EXISTS $incoming" || true' EXIT
in_db "pg_restore -U \"\$POSTGRES_USER\" -d $incoming --no-owner --single-transaction --exit-on-error" < "$file"
sql "DROP DATABASE IF EXISTS $target WITH (FORCE)"
sql "ALTER DATABASE $incoming RENAME TO $target"
trap - EXIT
echo "Restored $file into database $target."
