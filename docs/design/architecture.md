# Architecture

Covers packages 1.1 (foundations), 1.2 (accounts) 1.3 (graph core), 1.4 (roadmaps), 1.5 (catalog), 1.6
(manual builder), 1.7 (placement and enrollment), 1.8 (progress engine), 1.9 (XP ledger and levels), 1.10 (daily
queue) and 1.11 (frontend). The reasons are in [decisions](README.md#decisions).

## Components

```
browser ──► nginx (frontend container, 8080)
              │  serves the React build
              └─ /api ──► Spring Boot (backend, 8080)  ──► PostgreSQL
                              └─ 9090: health and metrics, private
```

| Component | Responsibility |
| --- | --- |
| `frontend` | React and TypeScript: sign-in, dashboard, daily quest, catalog, roadmaps, the builder and quests |
| nginx | Static files, `/api` proxy, states the client address, error envelope when the backend is down |
| `backend/app` | Spring Boot: HTTP, security, persistence |
| `backend/graph-core` | Plain Java: validation, layers, critical path, unlock rules, daily ranking |
| PostgreSQL | All state: accounts, sessions, rate limit counts |

The backend keeps no state in memory that another instance needs, so it can run as several instances.

### Backend packages

| Package | Holds now | Later |
| --- | --- | --- |
| `identity` | Accounts, sign-in, sessions, CSRF, roles, `/me`, owner check, a learner's budget and date, level | |
| `shared` | Error envelope, request ID, configuration, rate limiter, health, scheduling | |
| `blueprint` | Roadmaps, versions, draft save, text and URL rules, curated catalog and template loading | |
| `progress` | Enrollments, placement, resource selection, pacing, node and checklist progress, daily queue | |
| `gamification` | The daily activity log, the XP ledger and its reconciliation | Streaks |
| `planning` | Asking for a plan, previews and their acceptance; generation jobs and the worker; the safety review (generation is off until its policy is approved); goal matching and the shared cache (off); allowance, usage and spend limit | Node expansion |
| `notifications` | Empty | Phase 2 |
| `community` | Empty | Phase 4 |

## How a request flows

1. nginx overwrites `X-Forwarded-For` and forwards to the backend.
2. `RequestIdFilter` assigns the request ID used on every log line and response.
3. Spring Security loads the session from PostgreSQL. `SessionLifetimeFilter` ends one older than 30 days.
4. A state change must carry the CSRF token. Then the route rules apply.
5. `BodySizeFilter` refuses a body that is too large. The controller validates the body. Auth endpoints count the request against the rate limits.
6. A service does the work in a transaction. `PATCH /me`, enrolling, changing an enrollment and progress actions lock the user row first.
7. Any failure becomes `{code, message, details}`.

### API

| Endpoint | Access |
| --- | --- |
| `GET /api/health` | Public |
| `POST /api/auth/register`, `/api/auth/login` | Public, rate limited, CSRF token needed |
| `POST /api/auth/logout` | Signed in, rate limited |
| `GET`, `PATCH /api/me` | Signed in |
| `GET /api/roadmaps` | Signed in; lists your own |
| `POST /api/roadmaps`; `GET`, `PATCH`, `DELETE /api/roadmaps/{id}` | Signed in, owner only |
| `PUT /api/roadmaps/{id}/draft` | Signed in, owner only |
| `GET /api/catalog` | Signed in |
| `POST /api/roadmaps/{id}/enroll` | Signed in; own or listed curated roadmap |
| `GET /api/enrollments` | Signed in; lists your own |
| `GET`, `PATCH /api/enrollments/{id}` | Signed in, owner only |
| `POST /api/enrollments/{id}/nodes/{nodeKey}/start`, `complete`, `abandon`, `reopen` | Signed in, owner only |
| `PUT /api/enrollments/{id}/checklist/{itemId}` | Signed in, owner only; `itemId` is the item's stable key |
| `GET /api/me/daily` | Signed in |
| `GET /api/enrollments/{id}/daily` | Signed in, owner only |
| `GET /api/jobs/{id}`, `/api/jobs/{id}/events` | Signed in, owner only |
| `POST /api/roadmaps/generate` | Signed in, rate limited |
| `GET /api/jobs/{id}/preview`; `POST /api/jobs/{id}/accept`, `reject` | Signed in, owner only |
| `GET /api/me/allowance` | Signed in; your own |
| `GET /api/me/ai-keys`, `PUT`, `DELETE /api/me/ai-keys/{provider}`; `GET /api/ai-models` | Signed in; your own |
| `GET /api/auth/policy` | Public |
| `POST /api/goals/match`, `POST /api/me/policy-acceptances`, `PUT /api/me/cache-sharing` | Signed in |
| `POST /api/roadmaps/{id}/cache-report` | Signed in, owner of a cached copy, also while it is a preview |
| `GET /api/roadmaps/{id}` of a listed curated roadmap | Any signed-in user |
| `/api/admin/**` | Admin role. No endpoints yet |
| Anything else under `/api` | Signed in |

`/api/health` is public although §10 of the project plan lists public read access only for profiles and shared
roadmaps. It returns only whether the service is up.

## Frontend

| URL | Page |
| --- | --- |
| `/` | Dashboard: level, today's queue, active quests and ways to start |
| `/daily` | Daily quest: budget used and left, sessions, one quest or all |
| `/catalog` | Curated roadmaps |
| `/roadmaps`, `/roadmaps/{id}` | Your roadmaps; one roadmap, with Edit Mode for its owner |
| `/roadmaps/{id}/enroll` | Starting a quest |
| `/enrollments/{id}` | A quest: skill tree or list, step drawer and schedule |

Sign-in is shown in place of whatever page was asked for.

| File | Holds |
| --- | --- |
| `api.ts` | Every call, with the session cookie, CSRF header and `X-Account-Id` |
| `router.tsx`, `queries.ts`, `useLive.ts` | URLs, the query cache, and ignoring late answers |
| `Dashboard.tsx`, `DailyPage.tsx`, `Catalog.tsx`, `RoadmapList.tsx` | The list pages |
| `enroll/` | The enrollment form, placement choices and the schedule |
| `quest/` | Skill tree with keyboard moves, list mode, step drawer and optimistic changes |
| `editor/draft.ts`, `gates.ts` | The draft, its one reducer, and the server's graph gates for instant feedback |
| `editor/layout.ts` | Dagre placing, run by `quest/layout.worker.ts` |
| `editor/RoadmapPage.tsx` | Saving, refusals, conflicts, signing in again and the leave warning |

User text is always rendered as text, and only `http` and `https` addresses become links. A step's state is told by
icon, word and border, never by colour alone. See [0043](decisions/0043-app-shell-and-quest-screens.md) and
[0044](decisions/0044-calls-name-their-account.md).

## Graph core

The draft save calls the validator. Enrolling and progress actions use the unlock rules, pacing the levels, and the daily
queue the critical path and the ranking.

| Entry point | Answers |
| --- | --- |
| `GraphValidator.validate` | Is this graph valid (cycles, goals, edges, limits, prerequisite modes)? If not, every failure |
| `GraphLayers.of` | Levels, parallel groups and critical path |
| `CriticalPath.of` | Longest path and each node's weight, from remaining minutes |
| `UnlockEvaluator` | Which nodes are eligible, given completed and placement-credited ones |
| `DailyRanking` | The order of the open nodes, and which fit in the minutes left |

Edges run from a prerequisite to the node that needs it. No algorithm recurses, so long chains are safe.

## Data model

| Table | Migration | Holds |
| --- | --- | --- |
| `users` | `V2` | Email, username, password hash, timezone, daily budget, streak and XP fields, role |
| `spring_session`, `spring_session_attributes` | `V3` | Sessions, in Spring Session's own schema |
| `rate_limit_counters` | `V4` | One row per limit bucket and window; names stored as SHA-256 |
| `roadmaps`, `roadmap_versions` | `V5`, `V21` | Owner, title, goal, visibility, latest version, whether it is a preview; numbered immutable versions |
| `nodes`, `edges`, `node_checklist_items`, `node_resources` | `V5` | The graph of one version |
| `catalog_entries`, `catalog_names` | `V6` | One curated roadmap per goal; goal and aliases, unique |
| `template_versions`, `node_placement_rules` | `V6` | Approval evidence; what each starting level may skip |
| `enrollments` | `V7`, `V21` | A learner, a pinned version, status, schedule, resource limits, progress revision, health notice |
| `node_progress`, `checklist_progress` | `V7`, `V8` | State by stable node key and checklist ticks; the date first counted |
| `daily_activity_log` | `V8` | One row for a learner's local day: nodes completed, XP earned, qualifying |
| `placement_credits` | `V7` | Nodes the learner said they already know |
| `xp_ledger` | `V9` | Every XP award; append-only, unique for an enrollment, reason and thing rewarded |
| `shedlock` | `V10` | Which instance holds each scheduled job |
| `generation_jobs` | `V11`, `V21` | Planning work: owner, state, attempts, lease, deadline, input, result or error; the state of its preview |
| `plan_outcomes` (view) | `V22` | When each plan was asked for, shown, accepted and first worked on, by source |
| `policy_acceptances` | `V12` | Which policy version a user accepted, and when; `users` holds the sharing opt-in |
| `plan_cache`, `cache_contributions`, `cache_events` | `V13` | Shared plans without a user, the private link to who shared each, and the cache log |
| `user_api_keys`, `user_key_changes` | `V17`, `V19` | A user's encrypted provider keys, and a count of changes to them |
| `ai_allowances`, `ai_usage` | `V14`, `V15` | Units reserved and used per user, model and month; tokens and cost of each attempt |

`V1` only establishes Flyway history. `users.total_xp` is a cached sum of the ledger. Streak columns exist but nothing
changes them until 2.8.

## Curated catalog

Templates are files in the app. At startup `TemplateLoader` checks each version with the same gates as a user's save and
loads it only with a matching approval. No screen or endpoint manages the catalog; see the
[runbook](../runbooks/catalog.md). No real template ships yet, so the catalog is empty.

## Enrollment

Enrolling pins the latest version without copying it. It locks the user row, then the roadmap (shared), checks the
placement answers, and writes the enrollment, its credits and every other node's first state in one transaction. The
pace and the fitting resources are not stored: each read works them out from the pinned version and the present schedule,
so a change of schedule follows the same rules. No model is called, and enrolling earns no XP or activity.

## Progress

Each action locks the user row, then the enrollment row, checks the move with the pure rules in `Transitions` and writes
in one transaction. Completion records the day's activity, settles the direct successors and sets the enrollment
completed when every required goal is completed or credited; reopening does the reverse and takes nothing back that was
counted. Replays write nothing. See [0040](decisions/0040-progress-engine.md).

## XP

The completion transaction writes each award to the ledger and adds only what it wrote to the account's total and the
day's XP. A node earns its pinned version's value, the last node of a tier 50 and completing the roadmap 200, each once
for an enrollment. `GET` and `PATCH /api/me`, and sign-in, report `xp: {total, level}`. A daily job compares totals with
the ledger and reports a difference. See [0041](decisions/0041-xp-ledger.md) and the
[runbook](../runbooks/xp-reconciliation.md).

## Daily queue

`GET /api/me/daily` ranks the available and started nodes of every active enrollment and fills what is left of the
account's budget, ending with a partial session if only larger work remains. An enrollment's view filters the same queue.
It is worked out on each read in one read-only `REPEATABLE_READ` transaction, takes no lock and stores nothing. See
[0042](decisions/0042-daily-queue.md).

## AI allowance and spend

Creating a job reserves one unit of the user's monthly allowance and checks the day's spend limit; the job's end uses the unit
or gives it back. Each attempt has a usage row. See
[0047](decisions/0047-allowance-and-spend.md).

## Generation

A worker calls the configured model once per attempt, through a client made for that call, checks the draft and saves it
with the job's end. Anthropic, OpenAI, Gemini, OpenRouter and Groq are supported. See
[0048](decisions/0048-generation-worker.md).

The request and the draft are each checked by word rules and a short model call. Generation stays off until a person
adds and approves a safety policy. See [0051](decisions/0051-safety-review.md).

Asking for a plan gives the catalog's roadmap, or a job to follow. The job's plan, fresh or from the shared cache, is a
hidden roadmap that its owner sees as a preview. Accepting it makes it theirs and starts one quest in one transaction;
rejecting it, or seven days, deletes it. See [0052](decisions/0052-preview-and-acceptance.md) and the
[runbook](../runbooks/plan-previews.md).

A user may instead store their own provider key, encrypted and bound to them, and choose it for a request. That is off
until a provider is listed and a secret is set. See [0049](decisions/0049-own-provider-keys.md).

## Planned: islands and trees (not built)

Each user has islands, one for each skill, that grow with completed work, and each roadmap run has a sakura tree. A plain
Java module `island-core` will generate the land from a seed, so layouts are not stored, and the app package `islands`
will record growth inside the completion transaction. The API will return data, not 3D files. See
[0050](decisions/0050-living-islands.md) and the [addendum](../project-plan-addendum.md).

## Security

- **Sign-in:** bcrypt. The same answer for a wrong password and an unknown email.
- **Sessions:** server-side, revoked at logout, 7 days idle, 30 days in total.
- **CSRF:** cookie and header pair on every state change.
- **Client address:** set by the proxy, never taken from the client.
- **Rate limits:** per address, per email and address, and per email; logout separately.
- **Ownership:** one check, the same 404 for missing and foreign items.
- **Logs:** no passwords, hashes, emails, tokens or session IDs. PostgreSQL error detail is turned off.
- **Input:** strict JSON, validated fields, bounded bodies and lists, plain text, web URLs only.

## Configuration

`application.yml` under `quest-engine` holds graph limits, the default daily budget, rate limits, the model, its token limits and prices, the daily spend limit, plan sizes and the sites a plan may link to.
Model provider keys are environment variables. Secrets come from
environment variables. Session lifetimes are under `server.servlet.session`. Several values are placeholders.

## Phase 1 gate tests

Package 1.12 adds tests, not features: joined completions against real PostgreSQL (`NodeCompletionIT`), two learners on a
made-up template (`TwoLearnersIT`), manual and curated browser runs and render and daily-view timings (`builder.e2e.ts`),
and API p95 (`check-enrollments.sh`). The curated run skips while no template is approved. Open items are in the
[phase estimate](phase-estimate.md#open-phase-1-gate-blockers).

## Deployment and operations

`scripts/start` builds and runs the stack locally. CI builds, tests on real PostgreSQL, proves the `graph-core` rule,
starts the stack, checks roadmaps, the catalog, enrollments, the app in a browser and sign-in through the proxy, and tests a
restore. No staging or production environment exists. See [deploy](../runbooks/deploy.md) and [backup and restore](../runbooks/backup-restore.md).
