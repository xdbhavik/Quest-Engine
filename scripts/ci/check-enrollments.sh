#!/usr/bin/env bash
# Checks enrollments through the frontend proxy of a running local stack: enroll in a saved roadmap, read and list the
# enrollment, change its schedule, work on its nodes and a checklist item, read the daily queue on the way, read the
# enrollment after the roadmap is deleted, then abandon it, checking the XP the work earns. Then times the reads and
# writes of an account with several 200-node enrollments against the 300 ms p95 of task 1.12.6, on this machine and
# one request at a time. Removes the rows it created.
set -euo pipefail
cd "$(dirname "$0")/../.."

base="http://$(docker compose port frontend 8080)"
run="$(date +%s)$RANDOM"
username="checkenroll$run"
email="$username@example.invalid"
password="check-enroll-$run-$RANDOM$RANDOM"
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
  local enrollments="SELECT id FROM enrollments WHERE user_id IN ($owner)"
  local roadmaps="SELECT id FROM roadmaps WHERE owner_id IN ($owner)"
  local versions="SELECT id FROM roadmap_versions WHERE roadmap_id IN ($roadmaps)"
  local nodes="SELECT id FROM nodes WHERE version_id IN ($versions)"
  {
    echo "BEGIN;"
    # The XP ledger is append-only. A transaction that names a user may delete that user's rows, as account deletion does.
    echo "DO \$do\$ BEGIN PERFORM set_config('quest_engine.deleting_user', id::text, true)"
    echo "    FROM users WHERE username = '$username'; END \$do\$;"
    echo "DELETE FROM xp_ledger WHERE user_id IN ($owner);"
    echo "DELETE FROM checklist_progress WHERE enrollment_id IN ($enrollments);"
    echo "DELETE FROM node_progress WHERE enrollment_id IN ($enrollments);"
    echo "DELETE FROM placement_credits WHERE enrollment_id IN ($enrollments);"
    echo "DELETE FROM enrollments WHERE user_id IN ($owner);"
    echo "DELETE FROM daily_activity_log WHERE user_id IN ($owner);"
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
    echo "COMMIT;"
  } | psql_db || echo "Could not remove the test rows of $username." >&2
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT

fail() { echo "ENROLLMENT CHECK FAILED: $*" >&2; exit 1; }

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

has() { grep -qF "$1" "$work/body" || fail "no $1 in: $(head -c 2000 "$work/body")"; }

first_id() { sed -n 's/^{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body"; }

request GET /api/me 401
[ -n "$(csrf)" ] || fail "the first GET set no XSRF-TOKEN cookie"
request POST /api/auth/register 201 "{\"email\":\"$email\",\"username\":\"$username\",\"password\":\"$password\"}"
request POST /api/auth/login 200 "{\"email\":\"$email\",\"password\":\"$password\"}"
user_id=$(first_id)
[ -n "$user_id" ] || fail "login returned no user ID"

request POST /api/roadmaps 201 '{"title":"Check enrollment"}'
roadmap=$(first_id)
[ -n "$roadmap" ] || fail "create returned no roadmap ID"
request PUT "/api/roadmaps/$roadmap/draft" 200 '{"baseVersionId":null,"nodes":[
  {"key":"new:a","title":"First","tier":1,"estimatedMinutes":30,"requiredGoal":false,"checklist":[{"label":"Item","estimatedMinutes":5}],"resources":[]},
  {"key":"new:b","title":"Goal","tier":1,"estimatedMinutes":60,"requiredGoal":true,"checklist":[],"resources":[]}],
  "edges":[{"from":"new:a","to":"new:b"}]}'
version=$(sed -n 's/^{"version":{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
[ -n "$version" ] || fail "the save returned no version ID"

body="{\"versionId\":\"$version\",\"startingLevel\":\"BEGINNER\",\"confirmedNodeKeys\":[],\"dailyMinutes\":30}"
request POST "/api/roadmaps/$roadmap/enroll" 201 "$body"
enrollment=$(first_id)
[ -n "$enrollment" ] || fail "enrolling returned no enrollment ID"
has '"planSource":"MANUAL"'
request POST "/api/roadmaps/$roadmap/enroll" 409 "$body"

request GET "/api/enrollments/$enrollment" 200
has '"state":"AVAILABLE"'
has '"state":"LOCKED"'
has '"requiredMinutes":90'
request GET /api/enrollments 200
has "\"id\":\"$enrollment\""

today=$(date -u +%F)
request PATCH "/api/enrollments/$enrollment" 200 "{\"targetDate\":\"$today\"}"
has '"progressRevision":1'
request GET "/api/enrollments/$enrollment" 200
has '"shortfallMinutes":60'

node_key() { grep -o "\"key\":\"[0-9a-f-]\{36\}\",\"title\":\"$1\"" "$work/body" | head -1 | cut -d'"' -f4; }
first=$(node_key First)
goal=$(node_key Goal)
item=$(sed -n 's/.*"checklist":\[{"key":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
[ -n "$first" ] && [ -n "$goal" ] && [ -n "$item" ] || fail "no node or item keys in: $(head -c 2000 "$work/body")"
nodes="/api/enrollments/$enrollment/nodes"
checklist="/api/enrollments/$enrollment/checklist/$item"

# The account has 60 minutes a day, so the only open node fits whole.
request GET /api/me/daily 200
has '"budgetMinutes":60,"spentMinutes":0,"remainingMinutes":60'
has '"minutes":30,"partial":false'
request GET "/api/enrollments/$enrollment/daily" 200
has "\"nodeKey\":\"$first\""

request POST "$nodes/$goal/start" 409
has '"state":"LOCKED"'
request POST "$nodes/$first/start" 200
has '"state":"IN_PROGRESS"'
request POST "$nodes/$first/abandon" 200
has '"state":"AVAILABLE"'
request POST "$nodes/$first/start" 200
request PUT "$checklist" 200 '{"done":true}'
has '"progressRevision":5'
request PUT "$checklist" 200 '{"done":true}'
has '"progressRevision":5'
request GET /api/me/daily 200
has '"spentMinutes":5,"remainingMinutes":55'
has '"remainingMinutes":25,"minutes":25'
request POST "$nodes/$first/complete" 200
has '"state":"COMPLETED"'
request POST "$nodes/$first/complete" 200
has '"progressRevision":6'
request POST "$nodes/$goal/start" 200
request POST "$nodes/$goal/complete" 200
has '"enrollmentStatus":"COMPLETED"'
request GET /api/me/daily 200
has '"spentMinutes":90,"remainingMinutes":0,"items":[],"emptyReason":"NO_ELIGIBLE_WORK"'
request POST "$nodes/$goal/reopen" 200
has '"enrollmentStatus":"ACTIVE"'
request POST "$nodes/$goal/start" 200
request POST "$nodes/$first/reopen" 200
has '"prerequisiteReopened":true'
request GET "/api/enrollments/$enrollment" 200
has '"done":true'
has '"prerequisiteReopened":true'
day=$(echo "SELECT tasks_completed, qualifying FROM daily_activity_log WHERE user_id = '$user_id';" | psql_db)
[ "$day" = "2|t" ] || fail "the activity log holds $day, not 2|t"
# Two nodes, their tier and the roadmap, each paid once however often they were completed.
awards=$(echo "SELECT string_agg(reason, ',' ORDER BY reason) FROM xp_ledger WHERE user_id = '$user_id';" | psql_db)
[ "$awards" = "NODE,NODE,ROADMAP,TIER" ] || fail "the XP ledger holds $awards, not NODE,NODE,ROADMAP,TIER"
xp=$(echo "SELECT sum(amount) FROM xp_ledger WHERE user_id = '$user_id';" | psql_db)
request GET /api/me 200
has "\"xp\":{\"total\":$xp,\"level\":"

request DELETE "/api/roadmaps/$roadmap" 204
request GET "/api/enrollments/$enrollment" 200
has '"title":"Check enrollment"'
request PATCH "/api/enrollments/$enrollment" 200 '{"status":"ABANDONED"}'
has '"status":"ABANDONED"'
request PATCH "/api/enrollments/$enrollment" 409 '{"dailyMinutes":10}'

# 200 nodes in four layers of 50, each node with two items. Every node leads on to the last layer, which holds the goals,
# so each enrollment has 50 open nodes and 297 links.
large_graph() {
  awk 'BEGIN {
    printf "{\"baseVersionId\":null,\"nodes\":["
    for (i = 0; i < 200; i++) {
      printf "%s{\"key\":\"new:n%d\",\"title\":\"Node %d\",\"tier\":%d,\"estimatedMinutes\":%d,", (i ? "," : ""), i, i, int(i / 50) + 1, 10 + i % 50
      printf "\"requiredGoal\":%s,\"resources\":[],", (i >= 150 ? "true" : "false")
      printf "\"checklist\":[{\"label\":\"Read\",\"estimatedMinutes\":5},{\"label\":\"Practise\",\"estimatedMinutes\":5}]}"
    }
    printf "],\"edges\":["
    for (i = 0; i < 150; i++) {
      printf "%s{\"from\":\"new:n%d\",\"to\":\"new:n%d\"}", (i ? "," : ""), i, i + 50
      if (i % 50 != 49) printf ",{\"from\":\"new:n%d\",\"to\":\"new:n%d\"}", i, i + 51
    }
    printf "]}"
  }'
}
large_graph > "$work/large.json"
# Today's 90 minutes are spent. A bigger budget gives the timed reads a queue to build.
request PATCH /api/me 200 '{"dailyBudgetMinutes":600}'
large=5
target=$(date -u -d '+7 days' +%F 2>/dev/null || date -u -v+7d +%F)
for i in $(seq "$large"); do
  request POST /api/roadmaps 201 '{"title":"Check timing"}'
  roadmap=$(first_id)
  [ -n "$roadmap" ] || fail "create returned no roadmap ID"
  request PUT "/api/roadmaps/$roadmap/draft" 200 @- < "$work/large.json"
  version=$(sed -n 's/^{"version":{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
  [ -n "$version" ] || fail "the save returned no version ID"
  request POST "/api/roadmaps/$roadmap/enroll" 201 \
    "{\"versionId\":\"$version\",\"startingLevel\":\"BEGINNER\",\"confirmedNodeKeys\":[],\"targetDate\":\"$target\"}"
  enrollment=$(first_id)
  [ -n "$enrollment" ] || fail "enrolling returned no enrollment ID"
done

# Each endpoint is called 45 times, the first 5 to warm up, one request at a time.
samples=45
slow=""

# sample METHOD PATH EXPECTED_STATUS [JSON]: one request, whose seconds are added to $work/times.
sample() {
  local method=$1 path=$2 expected=$3 json=${4:-} answer
  local args=(--silent --show-error --max-time 30 -X "$method" -b "$jar" -o "$work/body" -w '%{http_code} %{time_total}')
  if [ "$method" != GET ]; then args+=(-H "X-XSRF-TOKEN: $(csrf)"); fi
  if [ -n "$json" ]; then args+=(-H 'Content-Type: application/json' --data "$json"); fi
  answer=$(curl "${args[@]}" "$base$path") || fail "$method $path failed"
  [ "${answer% *}" = "$expected" ] ||
    fail "$method $path returned ${answer% *}, not $expected: $(head -c 2000 "$work/body")"
  echo "${answer#* }" >>"$work/times"
}

# report LABEL: prints what the samples took, notes a p95 over 300 ms and starts the next set.
report() {
  local times median p95 slowest
  times=$(tail -n +6 "$work/times" | sort -n)
  [ "$(wc -l <<<"$times")" -eq 40 ] || fail "not every timed call of $1 answered"
  median=$(awk 'NR == 20 { printf "%d", $1 * 1000 }' <<<"$times")
  p95=$(awk 'NR == 38 { printf "%d", $1 * 1000 }' <<<"$times")
  slowest=$(awk 'END { printf "%d", $1 * 1000 }' <<<"$times")
  echo "$1: median $median ms, p95 $p95 ms, slowest $slowest ms."
  [ "$p95" -le 300 ] || slow="$slow $1 ($p95 ms);"
  rm "$work/times"
}

# read_often LABEL PATH
read_often() {
  local i
  for i in $(seq "$samples"); do sample GET "$2" 200; done
  report "$1"
}

sql_value() { echo "$1" | psql_db | tr -d '\r'; }

echo "Timed over $large enrollments of 200 nodes:"
read_often "GET /api/me" /api/me
read_often "GET /api/me/daily" /api/me/daily
# The timed queue has work in it.
has '"partial":'
read_often "GET /api/enrollments/{id}/daily" "/api/enrollments/$enrollment/daily"
read_often "GET /api/enrollments" /api/enrollments
read_often "GET /api/enrollments/{id}" "/api/enrollments/$enrollment"
read_often "GET /api/roadmaps/{id} of 200 nodes" "/api/roadmaps/$roadmap"
read_often "GET /api/catalog ($(sql_value 'SELECT count(*) FROM catalog_entries WHERE active;') entries)" /api/catalog

# The last enrollment has 50 open nodes: each start and each completion is on another one.
sql_value "SELECT node_key FROM node_progress WHERE enrollment_id = '$enrollment' AND state = 'AVAILABLE'
  ORDER BY node_key LIMIT $samples;" >"$work/open"
[ "$(wc -l <"$work/open")" -eq "$samples" ] || fail "fewer than $samples open nodes to time"
for node in $(cat "$work/open"); do sample POST "/api/enrollments/$enrollment/nodes/$node/start" 200; done
report "POST start a node"
for node in $(cat "$work/open"); do sample POST "/api/enrollments/$enrollment/nodes/$node/complete" 200; done
report "POST complete a node"

# Ticked and cleared in turn, so that every call writes.
item=$(sql_value "SELECT i.checklist_key FROM node_checklist_items i JOIN nodes n ON n.id = i.node_id
  JOIN enrollments e ON e.version_id = n.version_id WHERE e.id = '$enrollment' AND n.node_key = '$node' LIMIT 1;")
[ -n "$item" ] || fail "no checklist item to time"
for i in $(seq "$samples"); do
  sample PUT "/api/enrollments/$enrollment/checklist/$item" 200 "{\"done\":$([ $((i % 2)) = 1 ] && echo true || echo false)}"
done
report "PUT a checklist item"

# Each save is a new version of a roadmap nobody is enrolled in.
request POST /api/roadmaps 201 '{"title":"Check saving"}'
saved=$(first_id)
[ -n "$saved" ] || fail "create returned no roadmap ID"
base_version=null
for i in $(seq "$samples"); do
  sed "s/\"baseVersionId\":null/\"baseVersionId\":$base_version/" "$work/large.json" >"$work/draft.json"
  sample PUT "/api/roadmaps/$saved/draft" 200 "@$work/draft.json"
  version=$(sed -n 's/^{"version":{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
  [ -n "$version" ] || fail "the save returned no version ID"
  base_version="\"$version\""
done
report "PUT a 200-node draft"

[ -z "$slow" ] || fail "p95 over 300 ms:$slow"
echo "ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress, the daily queue, abandon and the timings work through $base."
