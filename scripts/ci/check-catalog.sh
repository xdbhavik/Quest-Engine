#!/usr/bin/env bash
# Checks that a running local stack lists exactly what is approved in the repository: every approved version loaded from
# the file as it is, and every active entry listed by GET /api/catalog with a readable roadmap. It names no template, so
# it also passes while there is none. Removes the rows it created.
set -euo pipefail
cd "$(dirname "$0")/../.."
export LC_ALL=C

catalog=backend/app/src/main/resources/catalog
base="http://$(docker compose port frontend 8080)"
run="$(date +%s)$RANDOM"
username="checkcat$run"
email="$username@example.invalid"
password="check-cat-$run-$RANDOM$RANDOM"
work=$(mktemp -d)
jar="$work/cookies"
user_id=""

psql_db() { docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -qAt'; }
sha256() { { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1; }
# Buckets whose names depend on the client address.
address_buckets() {
  echo "SELECT bucket FROM rate_limit_counters WHERE bucket LIKE 'auth:ip:%' OR bucket LIKE 'auth:user-ip:%';" | psql_db
}

# Those that existed before this run belong to someone else and are left alone.
before=$(address_buckets)

cleanup() {
  status=$?
  {
    if [ -n "$user_id" ]; then echo "DELETE FROM spring_session WHERE principal_name = '$user_id';"; fi
    echo "DELETE FROM users WHERE username = '$username';"
    echo "DELETE FROM rate_limit_counters WHERE bucket = 'auth:user:$(printf '%s' "$email" | sha256)';"
    for bucket in $(address_buckets); do
      grep -qxF "$bucket" <<<"$before" || echo "DELETE FROM rate_limit_counters WHERE bucket = '$bucket';"
    done
  } | psql_db || echo "Could not remove the test rows of $username." >&2
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT

fail() { echo "CATALOG CHECK FAILED: $*" >&2; exit 1; }

csrf() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar"; }

# request METHOD PATH EXPECTED_STATUS [JSON]
request() {
  local method=$1 path=$2 expected=$3 json=${4:-}
  local args=(--silent --show-error --max-time 30 -X "$method" -c "$jar" -b "$jar" -o "$work/body" -w '%{http_code}')
  if [ "$method" != GET ]; then args+=(-H "X-XSRF-TOKEN: $(csrf)"); fi
  if [ -n "$json" ]; then args+=(-H 'Content-Type: application/json' --data "$json"); fi
  status_code=$(curl "${args[@]}" "$base$path")
  [ "$status_code" = "$expected" ] ||
    fail "$method $path returned $status_code, not $expected: $(head -c 2000 "$work/body")"
}

# One line "template version hash" for each approved version: from 1 upward, up to the first without an approval.
approved() {
  local folder template version file hash
  for folder in "$catalog"/*/; do
    [ -d "$folder" ] || continue
    template=$(basename "$folder")
    version=1
    while [ -f "$folder/v$version.json" ] && [ -f "$folder/v$version.approval.json" ]; do
      file="$folder/v$version.json"
      hash=$(tr -d '\r' <"$file" | sha256)
      grep -q "\"$hash\"" "$folder/v$version.approval.json" || fail "$file was changed after it was approved"
      echo "$template $version $hash"
      version=$((version + 1))
    done
  done
}

approved >"$work/approved"
sort -o "$work/approved" "$work/approved"
echo "SELECT e.template_key || ' ' || v.version_no || ' ' || t.content_sha256 FROM catalog_entries e
  JOIN roadmap_versions v ON v.roadmap_id = e.roadmap_id JOIN template_versions t ON t.version_id = v.id;" |
  psql_db | tr -d '\r' | sort >"$work/loaded"
diff "$work/approved" "$work/loaded" >"$work/difference" ||
  fail "approved (<) and loaded (>) versions differ; see the backend log. $(cat "$work/difference")"

request GET /api/catalog 401
request POST /api/auth/register 201 "{\"email\":\"$email\",\"username\":\"$username\",\"password\":\"$password\"}"
request POST /api/auth/login 200 "{\"email\":\"$email\",\"password\":\"$password\"}"
user_id=$(sed -n 's/^{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
[ -n "$user_id" ] || fail "login returned no user ID"

request GET /api/catalog 200
grep -q '^{"entries":\[' "$work/body" || fail "no list of entries: $(head -c 500 "$work/body")"
cp "$work/body" "$work/listed"
listed=$({ grep -o '"roadmapId":"[0-9a-f-]*"' "$work/listed" || true; } | cut -d'"' -f4 | sort)
active=$(echo "SELECT roadmap_id FROM catalog_entries WHERE active;" | psql_db | tr -d '\r' | sort)
[ "$listed" = "$active" ] || fail "the catalog lists [$listed], but the active entries are [$active]"
for roadmap in $listed; do
  request GET "/api/roadmaps/$roadmap" 200
done

echo "CATALOG CHECK PASSED: $(wc -l <"$work/approved" | tr -d ' ') approved versions loaded," \
  "$(wc -w <<<"$listed" | tr -d ' ') entries listed."
