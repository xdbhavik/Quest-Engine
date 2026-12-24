#!/usr/bin/env bash
# Checks roadmaps through the frontend proxy of a running local stack: create, save, read and delete, then the largest
# graph, then that the proxy refuses a request over its size limit. Removes the rows it created.
set -euo pipefail
cd "$(dirname "$0")/../.."

base="http://$(docker compose port frontend 8080)"
run="$(date +%s)$RANDOM"
username="checkmap$run"
email="$username@example.invalid"
password="check-map-$run-$RANDOM$RANDOM"
work=$(mktemp -d)
jar="$work/cookies"
user_id=""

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
    if [ -n "$user_id" ]; then echo "DELETE FROM spring_session WHERE principal_name = '$user_id';"; fi
    echo "DELETE FROM users WHERE username = '$username';"
    echo "DELETE FROM rate_limit_counters WHERE bucket = 'auth:user:$(sha256 "$email")';"
    for bucket in $(address_buckets); do
      grep -qxF "$bucket" <<<"$before" || echo "DELETE FROM rate_limit_counters WHERE bucket = '$bucket';"
    done
  } | psql_db || echo "Could not remove the test rows of $username." >&2
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT

fail() { echo "ROADMAP CHECK FAILED: $*" >&2; exit 1; }

csrf() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar"; }

# request METHOD PATH EXPECTED_STATUS [FILE with the JSON body]
request() {
  local method=$1 path=$2 expected=$3 file=${4:-}
  local args=(--silent --show-error --max-time 60 -X "$method" -c "$jar" -b "$jar"
    -D "$work/headers" -o "$work/body" -w '%{http_code}')
  if [ "$method" != GET ]; then args+=(-H "X-XSRF-TOKEN: $(csrf)"); fi
  if [ -n "$file" ]; then
    status_code=$(curl "${args[@]}" -H 'Content-Type: application/json' --data-binary @- "$base$path" <"$file")
  else
    status_code=$(curl "${args[@]}" "$base$path")
  fi
  [ "$status_code" = "$expected" ] ||
    fail "$method $path returned $status_code, not $expected: $(head -c 2000 "$work/body")"
}

# json TEXT: writes the text to a file and prints its name.
json() {
  printf '%s' "$1" >"$work/request.json"
  echo "$work/request.json"
}

first_id() { sed -n "s/^[^{]*{$1\"id\":\"\([0-9a-f-]\{36\}\)\".*/\1/p" "$work/body"; }

# The largest graph: 200 nodes, 1,000 links, 1,000 checklist items and 600 resources, with long text.
largest_graph() {
  awk -v base="$1" '
    function fill(n,  s) { s = sprintf("%*s", n, ""); gsub(/ /, "a", s); return s }
    BEGIN {
      description = fill(2000); label = fill(160); url = "https://example.com/" fill(980)
      printf "{\"baseVersionId\":\"%s\",\"nodes\":[", base
      for (i = 0; i < 200; i++) {
        printf "%s{\"key\":\"new:%d\",\"title\":\"Node %d\",\"description\":\"%s\",\"tier\":1,", \
          (i ? "," : ""), i, i, description
        printf "\"estimatedMinutes\":30,\"requiredGoal\":%s,\"checklist\":[", (i == 199 ? "true" : "false")
        for (j = 0; j < 5; j++) printf "%s{\"label\":\"%s\",\"estimatedMinutes\":10}", (j ? "," : ""), label
        printf "],\"resources\":["
        for (j = 0; j < 3; j++)
          printf "%s{\"kind\":\"DOC\",\"url\":\"%s\",\"title\":\"Guide\",\"cost\":\"FREE\",\"language\":\"en\"}", \
            (j ? "," : ""), url
        printf "]}"
      }
      printf "],\"edges\":["
      count = 0
      for (step = 1; count < 1000; step++)
        for (from = 0; from + step < 200 && count < 1000; from++)
          printf "%s{\"from\":\"new:%d\",\"to\":\"new:%d\"}", (count++ ? "," : ""), from, from + step
      printf "]}"
    }'
}

# A refusal by the proxy itself, whose request ID is 32 hex digits. The backend's has another form.
refused_by_proxy() {
  grep -q '"code":"PAYLOAD_TOO_LARGE"' "$work/body" || fail "413 without the error envelope: $(head -c 500 "$work/body")"
  grep -Eqi '^X-Request-Id: [0-9a-f]{32}' "$work/headers" || fail "the 413 did not come from the proxy"
}

request GET /api/me 401
[ -n "$(csrf)" ] || fail "the first GET set no XSRF-TOKEN cookie"
request POST /api/auth/register 201 \
  "$(json "{\"email\":\"$email\",\"username\":\"$username\",\"password\":\"$password\"}")"
request POST /api/auth/login 200 "$(json "{\"email\":\"$email\",\"password\":\"$password\"}")"
user_id=$(first_id "")
[ -n "$user_id" ] || fail "login returned no user ID"

request POST /api/roadmaps 201 "$(json '{"title":"Check roadmap"}')"
roadmap=$(first_id "")
[ -n "$roadmap" ] || fail "create returned no roadmap ID"

draft='{"baseVersionId":null,"nodes":[{"key":"new:a","title":"Only step","tier":1,"estimatedMinutes":30,
  "requiredGoal":true,"checklist":[],"resources":[]}],"edges":[]}'
request PUT "/api/roadmaps/$roadmap/draft" 200 "$(json "$draft")"
version=$(sed -n 's/^{"version":{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
[ -n "$version" ] || fail "the save returned no version ID"
request PUT "/api/roadmaps/$roadmap/draft" 409 "$(json "$draft")"
request GET "/api/roadmaps/$roadmap" 200
grep -q '"title":"Only step"' "$work/body" || fail "the saved node was not read back"
grep -q "\"latestVersionId\":\"$version\"" "$work/body" || fail "the latest version is not the saved one"

largest_graph "$version" >"$work/largest.json"
size=$(wc -c <"$work/largest.json")
[ "$size" -gt 1048576 ] || fail "the largest graph is only $size bytes"
request PUT "/api/roadmaps/$roadmap/draft" 200 "$work/largest.json"
echo "Create, save, read and a $size byte graph work through $base."

{ printf '{"title":"'; head -c 70000 /dev/zero | tr '\0' a; printf '"}'; } >"$work/over.json"
request POST /api/roadmaps 413 "$work/over.json"
refused_by_proxy
{ printf '{"title":"'; head -c 4200000 /dev/zero | tr '\0' a; printf '"}'; } >"$work/over.json"
request PUT "/api/roadmaps/$roadmap/draft" 413 "$work/over.json"
refused_by_proxy

request DELETE "/api/roadmaps/$roadmap" 204
request GET "/api/roadmaps/$roadmap" 404
echo "ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted."
