#!/usr/bin/env bash
# Starts the whole stack. Creates .env with a random local password on first run.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ ! -f .env ]; then
  password=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')
  (umask 077; sed "s/^POSTGRES_PASSWORD=.*/POSTGRES_PASSWORD=$password/" .env.example > .env)
  echo "Created .env with a random database password."
fi
docker compose up --build --detach --wait
echo "Quest Engine is running at http://$(docker compose port frontend 8080)"
