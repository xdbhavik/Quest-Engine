#!/usr/bin/env bash
# Records a person's approval of one version of the privacy policy and terms, after they have read it. Writes
# v<version>.approval.json beside v<version>.md. From the next deploy everyone is asked to accept that version. Any later
# edit of the text voids the approval, so a change of wording is a new version.
#
#   scripts/content/approve-policy.sh <version> "<handle>"
#
# POLICY_DIR names another folder than the one that ships, for tests.
set -euo pipefail

fail() { echo "NOT APPROVED: $*" >&2; exit 1; }

[ $# -eq 2 ] || fail "usage: scripts/content/approve-policy.sh <version> \"<handle>\""
version=$1 handle=$2
folder=${POLICY_DIR:-$(dirname "$0")/../../backend/app/src/main/resources/policy}

LC_ALL=C
[[ $version =~ ^[1-9][0-9]{0,5}$ ]] || fail "a version is a number from 1"
# A handle, not an email address: the file is committed. These characters also need no escaping in JSON.
[[ $handle =~ ^[A-Za-z0-9._\ -]{1,80}$ && $handle =~ [A-Za-z0-9] ]] ||
  fail "the handle is up to 80 letters, digits, spaces, dots, underscores and hyphens"

file="$folder/v$version.md"
approval="$folder/v$version.approval.json"
[ -f "$file" ] || fail "there is no $file"
[ ! -e "$approval" ] || fail "$approval already exists. A changed text needs a new version."

# The app ignores carriage returns, so that a Windows checkout has the same hash.
hash=$(tr -d '\r' <"$file" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1)
printf '{\n  "sha256": "%s",\n  "approvedBy": "%s",\n  "approvedOn": "%s"\n}\n' \
  "$hash" "$handle" "$(date -u +%Y-%m-%d)" >"$approval"
echo "Approved policy version $version. Commit $approval, then rebuild and redeploy."
