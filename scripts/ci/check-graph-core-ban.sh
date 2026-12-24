#!/usr/bin/env bash
# Proves the graph-core rule works: adding a banned dependency must fail the build.
# Usage: check-graph-core-ban.sh [maven command]
set -euo pipefail
cd "$(dirname "$0")/../../backend"
mvn_cmd="${1:-./mvnw}"
work="graph-core/target/ban-check"
mkdir -p "$work"

"$mvn_cmd" -B -q -f graph-core/pom.xml validate
echo "ok: graph-core passes as it is"

for dep in org.springframework:spring-context:6.2.0 jakarta.persistence:jakarta.persistence-api:3.1.0; do
  IFS=: read -r group artifact version <<<"$dep"
  xml="<dependency><groupId>$group</groupId><artifactId>$artifact</artifactId><version>$version</version></dependency>"
  # A POM may have only one <dependencies> block, so add to the one that is there.
  sed "s#<dependencies>#<dependencies>$xml#" graph-core/pom.xml > "$work/pom.xml"
  if output=$("$mvn_cmd" -B -f "$work/pom.xml" validate 2>&1); then
    echo "FAILED: the build accepted $dep" >&2; exit 1
  fi
  if ! grep -q "graph-core must stay plain Java" <<<"$output"; then
    echo "FAILED: the build broke for another reason:" >&2; echo "$output" >&2; exit 1
  fi
  echo "ok: $dep is rejected"
done
