#!/usr/bin/env bash
# Extracts the migrations of the newest release tag (v*) that does not already contain HEAD.
# Prints the directory, or nothing when no release exists. Messages go to stderr.
set -euo pipefail
out="$(mkdir -p "$1" && cd "$1" && pwd)"
cd "$(git rev-parse --show-toplevel)"
path=backend/app/src/main/resources/db/migration
tag=$(git tag --list 'v*' --no-contains HEAD --sort=-v:refname | sed -n 1p)
if [ -z "$tag" ]; then
  echo "SKIPPED: no previous release (v* tag), so there is nothing to upgrade from." >&2
  exit 0
fi
git archive "$tag" "$path" | tar -x -C "$out"
echo "Previous release: $tag" >&2
echo "$out/$path"
