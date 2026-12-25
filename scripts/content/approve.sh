#!/usr/bin/env bash
# Records a reviewer's approval of one template version, after they have read it and opened every link in it. Writes
# v<version>.approval.json beside the template. Any later edit of the template voids it.
#
#   scripts/content/approve.sh <template> <version> "<handle>"
#
# CATALOG_DIR names another catalog folder than the one that ships, for tests.
set -euo pipefail

fail() { echo "NOT APPROVED: $*" >&2; exit 1; }

[ $# -eq 3 ] || fail "usage: scripts/content/approve.sh <template> <version> \"<handle>\""
template=$1 version=$2 handle=$3
catalog=${CATALOG_DIR:-$(dirname "$0")/../../backend/app/src/main/resources/catalog}

LC_ALL=C
[[ $template =~ ^[a-z0-9-]{1,40}$ ]] || fail "a template name is lowercase letters, digits and hyphens, at most 40"
[[ $version =~ ^[1-9][0-9]{0,5}$ ]] || fail "a version is a number from 1"
# A handle, not an email address: the file is committed. These characters also need no escaping in JSON.
[[ $handle =~ ^[A-Za-z0-9._\ -]{1,80}$ && $handle =~ [A-Za-z0-9] ]] ||
  fail "the handle is up to 80 letters, digits, spaces, dots, underscores and hyphens"

file="$catalog/$template/v$version.json"
approval="$catalog/$template/v$version.approval.json"
[ -f "$file" ] || fail "there is no $file"
[ ! -e "$approval" ] || fail "$approval already exists. A changed template needs a new version."

# The loader ignores carriage returns, so that a Windows checkout has the same hash.
hash=$(tr -d '\r' <"$file" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -d' ' -f1)
today=$(date -u +%Y-%m-%d)
printf '{\n  "sha256": "%s",\n  "approvedBy": "%s",\n  "approvedOn": "%s",\n  "linksCheckedOn": "%s"\n}\n' \
  "$hash" "$handle" "$today" "$today" >"$approval"
echo "Approved $template version $version. Commit $approval, then rebuild and redeploy."
