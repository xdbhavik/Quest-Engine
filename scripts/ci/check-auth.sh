#!/usr/bin/env bash
# Checks accounts through the frontend proxy of a running local stack: register, login, /me and logout, then that
# forged X-Forwarded-For headers do not dodge the rate limit. Removes the rows it created.
set -euo pipefail
cd "$(dirname "$0")/../.."

base="http://$(docker compose port frontend 8080)"
run="$(date +%s)$RANDOM"
username="checkauth$run"
email="$username@example.invalid"
password="check-auth-$run-$RANDOM$RANDOM"
work=$(mktemp -d)
jar="$work/cookies"
user_id=""

psql_db() { docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -qAt'; }
sha256() { printf '%s' "$1" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1; }
# Buckets whose names depend on the client address.
address_buckets() {
  echo "SELECT bucket FROM rate_limit_counters WHERE bucket LIKE 'auth:ip:%' OR bucket LIKE 'auth:user-ip:%'
    OR bucket LIKE 'logout:ip:%';" | psql_db
}

# Those that existed before this run belong to someone else and are left alone.
before=$(address_buckets)
user_keys=("$email")

cleanup() {
  status=$?
  {
    if [ -n "$user_id" ]; then
      echo "DELETE FROM spring_session WHERE principal_name = '$user_id';"
      echo "DELETE FROM rate_limit_counters WHERE bucket = 'logout:user:$(sha256 "$user_id")';"
    fi
    echo "DELETE FROM users WHERE username = '$username';"
    for key in "${user_keys[@]}"; do
      echo "DELETE FROM rate_limit_counters WHERE bucket = 'auth:user:$(sha256 "$key")';"
    done
    for bucket in $(address_buckets); do
      grep -qxF "$bucket" <<<"$before" || echo "DELETE FROM rate_limit_counters WHERE bucket = '$bucket';"
    done
  } | psql_db || echo "Could not remove the test rows of $username." >&2
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT

fail() { echo "AUTH CHECK FAILED: $*" >&2; exit 1; }

csrf() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$jar"; }

# request METHOD PATH EXPECTED_STATUS [JSON] [extra curl arguments]
request() {
  local method=$1 path=$2 expected=$3 json=${4:-}
  shift $(($# < 4 ? $# : 4))
  local args=(--silent --show-error --max-time 20 -X "$method" -c "$jar" -b "$jar"
    -D "$work/headers" -o "$work/body" -w '%{http_code}')
  if [ "$method" != GET ]; then args+=(-H "X-XSRF-TOKEN: $(csrf)"); fi
  if [ -n "$json" ]; then args+=(-H 'Content-Type: application/json' --data "$json"); fi
  status_code=$(curl "${args[@]}" "$@" "$base$path")
  if [ -n "$expected" ] && [ "$status_code" != "$expected" ]; then
    fail "$method $path returned $status_code, not $expected: $(cat "$work/body")"
  fi
}

request GET /api/me 401
[ -n "$(csrf)" ] || fail "the first GET set no XSRF-TOKEN cookie"
request POST /api/auth/register 201 "{\"email\":\"$email\",\"username\":\"$username\",\"password\":\"$password\"}"
request POST /api/auth/login 200 "{\"email\":\"$email\",\"password\":\"$password\"}"
user_id=$(sed -n 's/.*"id":"\([0-9a-f-]\{36\}\)".*/\1/p' "$work/body")
[ -n "$user_id" ] || fail "login returned no user ID"
cookie=$(grep -i '^Set-Cookie: SESSION=' "$work/headers") || fail "login set no session cookie"
grep -qi 'HttpOnly' <<<"$cookie" || fail "the session cookie is not HttpOnly"
grep -qi 'SameSite=Lax' <<<"$cookie" || fail "the session cookie is not SameSite=Lax"
request GET /api/me 200
grep -q "\"username\":\"$username\"" "$work/body" || fail "/me did not return the new account"
request POST /api/auth/logout 204
request GET /api/me 401
echo "Register, login, /me and logout work through $base."

# A different forged address and email on every attempt. Only the real address can then reach a limit.
for attempt in $(seq 1 12); do
  other="$username-$attempt@example.invalid"
  user_keys+=("$other")
  request POST /api/auth/login "" "{\"email\":\"$other\",\"password\":\"$password\"}" \
    -H "X-Forwarded-For: 198.51.100.$attempt"
  if [ "$status_code" = 429 ]; then break; fi
  [ "$status_code" = 401 ] || fail "login returned $status_code: $(cat "$work/body")"
done
[ "$status_code" = 429 ] || fail "forged X-Forwarded-For headers escaped the rate limit"
echo "AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit."
