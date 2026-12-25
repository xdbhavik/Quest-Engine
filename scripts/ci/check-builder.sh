#!/usr/bin/env bash
# Runs the browser tests of the builder against a running local stack, then removes the rows they created.
# Needs Node, the frontend's dependencies and Chromium: npm ci, then npx playwright install chromium.
set -euo pipefail
cd "$(dirname "$0")/../.."

base="http://$(docker compose port frontend 8080)"
run="$(date +%s)$RANDOM"
username="checkbuild$run"
email="$username@example.invalid"
password="check-build-$run-$RANDOM$RANDOM"

psql_db() { docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -qAt'; }
sha256() { printf '%s' "$1" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1; }
# Buckets whose names depend on the client address.
address_buckets() {
  echo "SELECT bucket FROM rate_limit_counters WHERE bucket LIKE 'auth:ip:%' OR bucket LIKE 'auth:user-ip:%';" | psql_db
}

# Those that existed before this run belong to someone else and are left alone.
before=$(address_buckets)

cleanup() {
  status=$?
  local owner="SELECT id FROM users WHERE username = '$username'"
  local roadmaps="SELECT id FROM roadmaps WHERE owner_id IN ($owner)"
  local versions="SELECT id FROM roadmap_versions WHERE roadmap_id IN ($roadmaps)"
  local nodes="SELECT id FROM nodes WHERE version_id IN ($versions)"
  {
    echo "UPDATE roadmaps SET latest_version_id = NULL WHERE owner_id IN ($owner);"
    echo "DELETE FROM node_resources WHERE node_id IN ($nodes);"
    echo "DELETE FROM node_checklist_items WHERE node_id IN ($nodes);"
    echo "DELETE FROM edges WHERE version_id IN ($versions);"
    echo "DELETE FROM nodes WHERE version_id IN ($versions);"
    echo "DELETE FROM roadmap_versions WHERE roadmap_id IN ($roadmaps);"
    echo "DELETE FROM roadmaps WHERE owner_id IN ($owner);"
    echo "DELETE FROM spring_session WHERE principal_name IN (SELECT id::text FROM users WHERE username = '$username');"
    echo "DELETE FROM users WHERE username = '$username';"
    echo "DELETE FROM rate_limit_counters WHERE bucket = 'auth:user:$(sha256 "$email")';"
    for bucket in $(address_buckets); do
      grep -qxF "$bucket" <<<"$before" || echo "DELETE FROM rate_limit_counters WHERE bucket = '$bucket';"
    done
  } | psql_db || echo "Could not remove the test rows of $username." >&2
  exit "$status"
}
trap cleanup EXIT

cd frontend
E2E_BASE_URL="$base" E2E_USERNAME="$username" E2E_PASSWORD="$password" npx playwright test
