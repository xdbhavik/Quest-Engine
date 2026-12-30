#!/usr/bin/env bash
# Checks planning jobs through the frontend proxy of a running local stack: read a job, then follow its events and see
# each one arrive while the stream is still open, which a buffering proxy would hold back. A stack without an approved
# safety policy makes no plans, so the job is written to the database and moved there, and asking for a plan must answer
# with 503. Removes the rows it created.
set -euo pipefail
cd "$(dirname "$0")/../.."

base="http://$(docker compose port frontend 8080)"
run="$(date +%s)$RANDOM"
username="checkjobs$run"
email="$username@example.invalid"
password="check-jobs-$run-$RANDOM$RANDOM"
work=$(mktemp -d)
jar="$work/cookies"
user_id=""
follower=""

psql_db() { docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -qAt'; }
sha256() { printf '%s' "$1" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1; }
# Buckets whose names depend on the client address.
address_buckets() {
  echo "SELECT bucket FROM rate_limit_counters WHERE bucket LIKE 'auth:ip:%' OR bucket LIKE 'auth:user-ip:%'
    OR bucket LIKE 'generation:ip:%';" | psql_db
}

# Those that existed before this run belong to someone else and are left alone.
before=$(address_buckets)

cleanup() {
  status=$?
  local owner="SELECT id FROM users WHERE username = '$username'"
  if [ -n "$follower" ]; then kill "$follower" 2>/dev/null || true; fi
  {
    echo "BEGIN;"
    echo "DELETE FROM ai_usage WHERE user_id IN ($owner);"
    echo "DELETE FROM generation_jobs WHERE user_id IN ($owner);"
    echo "DELETE FROM ai_allowances WHERE user_id IN ($owner);"
    if [ -n "$user_id" ]; then echo "DELETE FROM spring_session WHERE principal_name = '$user_id';"; fi
    echo "DELETE FROM users WHERE username = '$username';"
    echo "DELETE FROM rate_limit_counters WHERE bucket = 'auth:user:$(sha256 "$email")';"
    if [ -n "$user_id" ]; then
      echo "DELETE FROM rate_limit_counters WHERE bucket = 'generation:user:$(sha256 "$user_id")';"
    fi
    for bucket in $(address_buckets); do
      grep -qxF "$bucket" <<<"$before" || echo "DELETE FROM rate_limit_counters WHERE bucket = '$bucket';"
    done
    echo "COMMIT;"
  } | psql_db || echo "Could not remove the test rows of $username." >&2
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT

fail() { echo "JOB CHECK FAILED: $*" >&2; exit 1; }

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

# Waits up to 5 seconds for the text to reach the follower.
arrives() {
  local i
  for i in $(seq 50); do
    if grep -qF "$1" "$work/events" 2>/dev/null; then return; fi
    sleep 0.1
  done
  fail "no $1 within 5 seconds in: $(head -c 2000 "$work/events")"
}

request GET /api/me 401
[ -n "$(csrf)" ] || fail "the first GET set no XSRF-TOKEN cookie"
request POST /api/auth/register 201 "{\"email\":\"$email\",\"username\":\"$username\",\"password\":\"$password\"}"
request POST /api/auth/login 200 "{\"email\":\"$email\",\"password\":\"$password\"}"
user_id=$(sed -n 's/^{"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
[ -n "$user_id" ] || fail "login returned no user ID"

job=$(echo "WITH allowance AS (INSERT INTO ai_allowances (user_id, model, period_start, reserved)
    VALUES ('$user_id', 'check', date_trunc('month', now() AT TIME ZONE 'UTC'), 1) RETURNING id)
  INSERT INTO generation_jobs (user_id, key_source, model, allowance_id, attempt_cost_max, kind, input_json,
    client_request_key, deadline_at)
  SELECT '$user_id', 'OURS', 'check', id, 0, 'GENERATE', '{}', 'check', now() + interval '3 minutes' FROM allowance
  RETURNING id;" | psql_db | tr -d '\r')
[ -n "$job" ] || fail "no job was written"

request GET "/api/jobs/$job" 200
has '"status":"QUEUED"'
request GET /api/jobs/00000000-0000-0000-0000-000000000000/events 404
request GET "/api/jobs/$job/preview" 409
has '"code":"PREVIEW_UNAVAILABLE"'

# A topic that no catalog template has.
request POST /api/roadmaps/generate 503 "{\"requestKey\":\"$run\",\"topic\":\"Check $run\",\"level\":\"BEGINNER\",
  \"cost\":\"ANY\",\"keySource\":\"OURS\"}"
has '"code":"GENERATION_UNAVAILABLE"'
[ "$(echo "SELECT count(*) FROM generation_jobs WHERE user_id = '$user_id';" | psql_db | tr -d '\r')" = 1 ] ||
  fail "the refused request left a job"

curl --silent --show-error --no-buffer --max-time 30 -b "$jar" -o "$work/events" "$base/api/jobs/$job/events" &
follower=$!
arrives '"status":"QUEUED"'
kill -0 "$follower" 2>/dev/null || fail "the stream ended while the job was still queued"
echo "UPDATE generation_jobs SET status = 'FAILED', error_code = 'CHECK' WHERE id = '$job';" | psql_db
arrives '"status":"FAILED"'
wait "$follower" || fail "the stream did not end with the job"
follower=""

echo "JOB CHECK PASSED: reading a job and following its events work through $base, and without a policy no plan is made."
