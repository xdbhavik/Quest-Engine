#!/usr/bin/env bash
# Backs up the local database to a file. Usage: scripts/db/backup.sh [output file]
set -euo pipefail
cd "$(dirname "$0")/../.."
file="${1:-backups/questengine-$(date -u +%Y%m%dT%H%M%SZ).dump}"
mkdir -p "$(dirname "$file")"
trap 'rm -f "$file.partial"' EXIT
docker compose exec -T db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' > "$file.partial"
# Reading the contents list proves the archive is not cut short at the header.
docker compose exec -T db pg_restore --list < "$file.partial" > /dev/null
mv "$file.partial" "$file"
echo "$file"
