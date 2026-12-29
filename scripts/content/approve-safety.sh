#!/usr/bin/env bash
# Records a person's approval of one version of the safety policy, after they have read it. There are two:
#
#   scripts/content/approve-safety.sh <version> policy "<handle>"   the whole file, by whoever is responsible for it
#   scripts/content/approve-safety.sh <version> health "<handle>"   its health part, by a qualified reviewer such as a
#                                                                   doctor or dietitian
#
# Each writes v<version>.<part>.approval.json beside v<version>.json. Any later edit of the file voids both, so a change
# is a new version. See docs/content/safety-policy.md. SAFETY_DIR names another folder than the one that ships, for tests.
set -euo pipefail

fail() { echo "NOT APPROVED: $*" >&2; exit 1; }

[ $# -eq 3 ] || fail "usage: scripts/content/approve-safety.sh <version> policy|health \"<handle>\""
version=$1 part=$2 handle=$3
folder=${SAFETY_DIR:-$(dirname "$0")/../../backend/app/src/main/resources/safety}

LC_ALL=C
[[ $version =~ ^[1-9][0-9]{0,5}$ ]] || fail "a version is a number from 1"
[[ $part = policy || $part = health ]] || fail "what is approved is either policy or health"
# A handle, not an email address: the file is committed. These characters also need no escaping in JSON.
[[ $handle =~ ^[A-Za-z0-9._\ -]{1,80}$ && $handle =~ [A-Za-z0-9] ]] ||
  fail "the handle is up to 80 letters, digits, spaces, dots, underscores and hyphens"

file="$folder/v$version.json"
approval="$folder/v$version.$part.approval.json"
[ -f "$file" ] || fail "there is no $file"
[ ! -e "$approval" ] || fail "$approval already exists. A changed file needs a new version."

# The app ignores carriage returns, so that a Windows checkout has the same hash.
hash=$(tr -d '\r' <"$file" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1)
printf '{\n  "sha256": "%s",\n  "approvedBy": "%s",\n  "approvedOn": "%s"\n}\n' \
  "$hash" "$handle" "$(date -u +%Y-%m-%d)" >"$approval"
echo "Recorded the $part approval of safety policy version $version. Commit $approval, then rebuild and redeploy."
