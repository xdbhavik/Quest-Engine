# Quest Engine

Turns a goal into a skill tree and a daily work queue.

- `docs/project-plan.pdf`: the source of truth. Do not edit it.
- `docs/implementation-plan.md`: phases, task IDs and decisions.
- `docs/runbooks/`: deploying, and backup and restore.

## Start everything locally

You need Docker, running. From the repository root:

| System | Command |
| --- | --- |
| Windows | `powershell -ExecutionPolicy Bypass -File scripts/start.ps1` |
| macOS, Linux, Git Bash | `scripts/start.sh` |

Then open http://localhost:8080. The first run creates `.env` with a random database password.
`docker compose down` stops the stack and keeps its data. To change a port, edit `.env`.

If you delete `.env` but keep the data, the new password will not match the existing database.

## Run the tests

You need JDK 21, Node 24 or later, and Docker for the integration tests.

| What | Where | Command |
| --- | --- | --- |
| Backend, all tests | `backend` | `./mvnw verify` (Windows: `mvnw.cmd verify`) |
| Backend, unit tests only | `backend` | `./mvnw test` |
| Frontend | `frontend` | `npm ci`, then `npm test` and `npm run build` |
| graph-core dependency rule | root | `scripts/ci/check-graph-core-ban.sh` |
| The builder in a browser | root, stack rebuilt and running; first `npm ci` and `npx playwright install chromium` in `frontend` | `scripts/ci/check-builder.sh` |
| Accounts through the proxy | root, stack running | `scripts/ci/check-auth.sh` |
| Backup and restore | root, stack running and unused | `scripts/db/restore-test.sh` |

On Windows, use `mvnw.cmd` even from Git Bash. Without `unzip`, the shell wrapper downloads a
different archive and stops with a misleading checksum error.

For frontend work with live reload, start the stack, then run `npm run dev` in `frontend`.

## Accounts and sessions

| Endpoint | Does |
| --- | --- |
| `POST /api/auth/register` | `email`, `username`, `password` (12 characters to 72 bytes), optional `timezone`. Does not sign in |
| `POST /api/auth/login` | `email`, `password`. Starts a session and returns the `/api/me` body |
| `POST /api/auth/logout` | Ends the session |
| `GET /api/me` | Profile, timezone, daily budget and streak |
| `PATCH /api/me` | Changes `timezone` or `dailyBudgetMinutes`, and nothing else |

- Everything under `/api` needs a session except `/api/health`, register and login.
- A change (`POST`, `PATCH`) needs the value of the `XSRF-TOKEN` cookie in an `X-XSRF-TOKEN` header. Any `GET` sets the
  cookie, and login and logout replace it.
- Sessions are stored in PostgreSQL. One ends after 7 days unused (`server.servlet.session.timeout`), and 30 days after
  sign-in however much it is used (`server.servlet.session.cookie.max-age`, which the cookie shares). The session cookie is Secure unless `SERVER_SERVLET_SESSION_COOKIE_SECURE=false`,
  which only `docker-compose.yml` sets, for local HTTP.
- The auth endpoints are limited by `quest-engine.rate-limits`. Sign-in and registration count the client address
  (`auth.per-ip`), then the email from that address (`auth.per-user`), then the email from all addresses
  (`auth-per-email`). One address is stopped at the second limit before it can use up the third. About 10 addresses can
  still use up the email-wide limit (50 a minute) and keep the user from signing in, and with IPv6 one customer can hold
  that many /64 blocks. Logout uses the `auth` values with its own counts, per address and per user.

## Layout

| Path | Contents |
| --- | --- |
| `backend/graph-core` | Plain Java graph logic. The build fails if Spring, JPA or Hibernate is added |
| `backend/app` | Spring Boot app, one package per module, plus `shared` for errors, request IDs, rate limits and configuration |
| `frontend` | React app |

## Conventions

- **Errors.** Every `/api` failure returns `{code, message, details}`. Throw `ApiException` for expected failures.
- **Request ID.** Every log line of a request carries `requestId`, returned as `X-Request-Id`. Startup lines have none.
- **Settings.** Limits live under `quest-engine` in `application.yml`, and a bad value stops startup. Override one with
  an environment variable, such as `QUESTENGINE_GRAPH_MAXNODES`.
- **Migrations.** Never edit one that has been released. Add a new file instead.
- **Ownership.** Every write to a user's item, and every read of a private one, goes through `OwnerCheck`.
