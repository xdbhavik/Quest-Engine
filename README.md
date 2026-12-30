# Quest Engine

Turns a goal into a skill tree and a daily work queue.

A goal becomes a roadmap: a graph of steps, each unlocking the next. Starting a roadmap makes it a quest, and the app
picks what to work on each day within the time you have.

## Status

Updated 2026-12-30. [docs/progress.md](docs/progress.md) has the evidence for each task and what is still open.

| Area | State |
| --- | --- |
| Accounts, roadmaps built by hand, quests, daily queue, XP | Built (Phase 1) |
| Ready-made roadmaps | The catalog is built. It is empty until a person approves a template |
| AI generation | Jobs, shared cache, allowances, users' own keys and safety review are built (packages 2.1 to 2.5). **Users cannot generate a roadmap yet** |
| Phase 1 exit gate | Not passed: needs an approved template, a render timing on a mid-range laptop and team capacity inputs |
| Deployment | Nothing is deployed; no host is chosen |

Before AI generation can open: preview and acceptance, a safety policy written and approved by a person, a health
reviewer for health topics, and a trial with real models and keys. So far the models have only been faked in tests.

## Start everything locally

You need Docker, running. From the repository root:

| System | Command |
| --- | --- |
| Windows | `powershell -ExecutionPolicy Bypass -File scripts/start.ps1` |
| macOS, Linux, Git Bash | `scripts/start.sh` |

Then open http://localhost:8080. The first run creates `.env` from [`.env.example`](.env.example) with a random database
password. No API key is needed to start. Never commit `.env`.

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

The other checks that [CI](.github/workflows/ci.yml) runs are in `scripts/ci`.

On Windows, use `mvnw.cmd` even from Git Bash. Without `unzip`, the shell wrapper downloads a
different archive and stops with a misleading checksum error.

For frontend work with live reload, start the stack, then run `npm run dev` in `frontend`.

## Accounts and sessions

| Endpoint | Does |
| --- | --- |
| `GET /api/auth/policy` | The policy a new account accepts |
| `POST /api/auth/register` | `email`, `username`, `password` (12 characters to 72 bytes), optional `timezone`. Does not sign in |
| `POST /api/auth/login` | `email`, `password`. Starts a session and returns the `/api/me` body |
| `POST /api/auth/logout` | Ends the session |
| `GET /api/me` | Profile, timezone, daily budget and streak |
| `PATCH /api/me` | Changes `timezone` or `dailyBudgetMinutes`, and nothing else |

- Everything under `/api` needs a session except `/api/health` and the policy, register and login endpoints.
- A change (`POST`, `PUT`, `PATCH`, `DELETE`) needs the value of the `XSRF-TOKEN` cookie in an `X-XSRF-TOKEN` header. Any
  `GET` sets the cookie, and login and logout replace it.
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
| `scripts` | Start, CI checks, backup and restore, content approval |
| `docs` | Plans, design, runbooks and progress (below) |

## Documentation

### Plans and progress

| Document | What it holds |
| --- | --- |
| [Project plan](docs/project-plan.pdf) | The source of truth. Do not edit it |
| [Project plan addendum](docs/project-plan-addendum.md) | Later changes: living islands and trees, and when the real frontend is built |
| [Implementation plan](docs/implementation-plan.md) | Phases, task IDs and decisions |
| [Phase estimate inputs](docs/design/phase-estimate.md) | Size and dependencies of the remaining phases |
| [Progress](docs/progress.md) | What is done, with evidence, and what is open |
| [Package briefs and plans](docs/prompts/) | One brief and one approved plan for each work package |

### Design

| Document | What it holds |
| --- | --- |
| [Design index](docs/design/README.md) | Every decision record, with a short summary |
| [Architecture](docs/design/architecture.md) | How the parts fit together |
| [Decision records](docs/design/decisions/) | One record for each decision |

### Runbooks

| Runbook | For |
| --- | --- |
| [Deploy](docs/runbooks/deploy.md) | Deploying |
| [Backup and restore](docs/runbooks/backup-restore.md) | Database backups |
| [Catalog](docs/runbooks/catalog.md) | Ready-made roadmaps |
| [Shared plan cache](docs/runbooks/plan-cache.md) | Cached generated plans |
| [Users' own keys](docs/runbooks/own-keys.md) | Keys that users save for AI providers |
| [XP reconciliation](docs/runbooks/xp-reconciliation.md) | Checking XP totals |

### Content and assets

| Document | What it holds |
| --- | --- |
| [Curated templates](docs/content/templates.md) | How a ready-made roadmap is written and approved |
| [Safety policy](docs/content/safety-policy.md) | How a person writes and approves the safety policy |
| [Asset list](docs/assets/asset-list.md) | Models and art that the real frontend needs |

## Conventions

- **Errors.** Every `/api` failure returns `{code, message, details}`. Throw `ApiException` for expected failures.
- **Request ID.** Every log line of a request carries `requestId`, returned as `X-Request-Id`. Startup lines have none.
- **Settings.** Limits live under `quest-engine` in `application.yml`, and a bad value stops startup. Override one with
  an environment variable, such as `QUESTENGINE_GRAPH_MAXNODES`.
- **Migrations.** Never edit one that has been released. Add a new file instead.
- **Ownership.** Every write to a user's item, and every read of a private one, goes through `OwnerCheck`.
