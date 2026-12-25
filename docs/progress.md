# Progress

A task is done only with evidence. "Open" lists what is still needed, and from whom.

**CI, checked 2026-12-24.** `main` was pushed to GitHub up to `b02f952` (1.1). The one CI run there: `frontend` and `stack`
passed; `backend` failed at "Prove graph-core rejects Spring and JPA" (exit 1), so its tests did not run. The cause is not
yet known. Later commits are local only. Statements below that nothing is pushed or that CI has not run predate this check.

## Handoff (2026-12-24): start here

**The 1.5 mechanism is done locally; its content tasks are the user's.** Next is 1.6, after the user says "continue".
The shared generation cache for 2.2 is in `design/decisions/0031-shared-generation-cache.md`. Read this file,
`design/README.md` and `../README.md`.

### Where things stand

- 1.1 to 1.4 and the 1.5 mechanism are built and reviewed, and pass the local checks (sections below).
- The last commit of code is `b86f940`. Run `git log -3` for HEAD.
- `main` was pushed to GitHub on 2026-12-25 with the 1.5 commits, at the user's request. CI results of the pushes have
  not been checked. Statements elsewhere that commits are not pushed predate this. Nothing is deployed.
- The local Docker stack was last rebuilt at `2641eed` (1.5) and is running. Docker Desktop may need starting.
- **Docker detection:** Testcontainers sometimes reports "Could not find a valid Docker environment" in one test JVM. A
  rerun usually passes. The user said: if it persists, restart the containers (keep volumes and data) and carry on.

### Process for each package

1. Write `prompts/<package>.md`: files to read, exact task IDs, decisions and conventions, out of scope, required tests
   including failure cases, plan first, definition of done (includes `design/`, ends in a task evidence table).
2. `planner` drafts the plan and compares it with both source documents. Post it in full and wait for approval.
3. `builder` implements it: small local commits naming the task IDs, tests with the code.
4. `reviewer` checks the high-risk areas. Fix serious findings before calling the package done.
5. `runner` runs every test and check and updates this file. Then update `design/` and commit.
6. Report in under 10 lines, with a task-by-task evidence table, which subagents ran and why, and the doc changes.
7. Stop and wait for "continue".

Subagents are defined in `.claude/agents/`, with their models set there; no other model (such as fable) without approval,
and no subagent for trivial steps. The main session commits progress and design files.

Never mark a task done without evidence; "Product" tasks and ones needing the user's accounts stay open until the user
confirms. At a phase's exit gate, stop and show every gate item.

### Rules

- **Always ask first:** pushing, deploying, creating cloud resources, spending money, handling secrets, deleting files or
  data, adding a major dependency neither plan names, changing scope.
- **Never edit** `project-plan.pdf` or `implementation-plan.md`. If they conflict, the project plan wins: stop and report.
- After three failed attempts on one problem, stop and ask. After two, `builder` hands it to `planner` once.
- Never read or print `.env`. Stage files by name.

### Environment

- Windows. Run `./mvnw.cmd` from `backend/` (the shell `mvnw` fails here because `unzip` is missing) with
  `JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'`.
- `scripts/ci/check-graph-core-ban.sh` takes a Maven binary as its argument:
  `~/.m2/wrapper/dists/apache-maven-3.9.16/*/bin/mvn`.
- One Maven build at a time. Start the stack with `scripts/start.ps1`; it needs Docker running.
- Run `check-auth.sh` and `restore-test.sh` one after the other, not together.

### Open items

- **GitHub CI failed** on `b02f952` at "Prove graph-core rejects Spring and JPA". Cause unknown; the step's log is needed
  from the user. Later code has not run in CI.
- **From 1.1, for the user:** choose a host, then managed PostgreSQL, staging, rolling deploys and daily backups with a
  restore test.
- **Placeholders to confirm:** default daily budget, all rate limits including `auth-per-email`, session lifetimes, and
  the 1.4 caps and size limits marked (P) in the plan.
- **For 1.6:** add `GET /roadmaps`, the list of your own roadmaps.

## 1.1 Foundations

Checked on 2026-12-24 at commit `b02f952`, on Windows with local Docker. Nothing has been pushed or deployed.

| Task | Status | Evidence | Open |
| --- | --- | --- | --- |
| 1.1.1 Repository and modules | Done | Backend and frontend build. `check-graph-core-ban.sh` shows Spring and JPA are rejected | None |
| 1.1.2 CI | Partly done | `ci.yml` passes actionlint. `MigrationIT` migrates from empty. The previous-release check skips until a `v*` tag exists | You: create the remote, approve a push, confirm the first run |
| 1.1.3 Containers and hosting | Partly done | All three containers are healthy, and `/api/health` returns `UP` through the frontend. `runbooks/deploy.md` | You: choose a host, then provision PostgreSQL, staging and rolling deploys |
| 1.1.4 Backups | Partly done | `restore-test.sh` passed: 2 tables, 1,001 rows matched, 3 seconds. `runbooks/backup-restore.md` | You: turn on managed daily backups and restore one |
| 1.1.5 Error envelope | Done | `ApiErrorHandlingTest`, 19 passed | None |
| 1.1.6 Logs, request ID, latency | Done | `ObservabilityIT`, 11 passed: JSON lines, request ID, p50 and p95 | Connect Prometheus once a host exists |
| 1.1.7 Configuration | Done | `QuestEnginePropertiesTest`, 10 passed | You: confirm the placeholder daily budget and rate limits |

Totals: 29 unit tests and 12 integration tests passed, 1 skipped (previous release); 4 frontend tests passed.

No task has run on staging yet, because staging does not exist. That part of the definition of done stays open for all.

From 1.1: the default daily budget (60 minutes) and the other rate limits are still placeholders to confirm.

## 1.2 Accounts and sessions

Checked on 2026-12-24 at commit `8bf6dca`, on Windows with local Docker. Working tree: only the expected untracked `docs/design/` and `docs/prompts/1.3.md`. Design docs are in `docs/design/`. Nothing has been pushed or deployed.
**Overall: Partly done.** All seven tasks are done locally. CI and staging have not run, because the remote and staging do not exist yet.

| Task | Status | Commits | Evidence from this run |
| --- | --- | --- | --- |
| 1.2.1 Users table | Done | `6155995` | `UserSchemaIT` 15 passed |
| 1.2.2 Register, login, logout | Done | `2f3a109`, `135a12b`, `e2ce60e` | `AuthIT` 41 passed; `LogRedactionIT` 1 passed; `BcryptLimitTest` 1 passed; `check-auth.sh` exit 0 |
| 1.2.3 Session required for the API, CSRF, cookie | Done | `f37883f`, `96a836b`, `1b6596a` | `SecurityIT` 15 passed; `SecureCookieIT` 1 passed; `check-auth.sh` exit 0 |
| 1.2.4 Sessions in PostgreSQL | Done | `7ae44a3`, `282b9cc`, `b8e4d3b` (tests also `2f3a109`) | `SessionStoreIT` 2 passed; `SessionLifetimeIT` 5 passed; `SessionLifetimeSettingIT` 2 passed; `restore-test.sh` exit 0 with `spring_session` tables present |
| 1.2.5 GET and PATCH /me | Done | `f33282b`, `579fc0e`, `dd5a546` | `MeIT` 32 passed |
| 1.2.6 Rate limits on auth endpoints | Done | `f980a4e`, `96a836b`, `4ab989a`, `ba2296d`, `27582ba`, `8bf6dca` | `RateLimiterTest` 9 passed; `RateLimitIT` 18 passed; `check-auth.sh` showed forged `X-Forwarded-For` headers still hit the limit |
| 1.2.7 Owner check and admin rule | Done | `555bd47` | `OwnerCheckIT` 3 passed |

Commits were checked with `git cat-file` and `git log`: all 19 hashes in the table exist, and their subjects match the task numbers above.

### Checks run for package 1.2 (2026-12-24, HEAD `8bf6dca`)

| Check | Result | Exit |
| --- | --- | --- |
| Backend `mvnw.cmd -B -ntp verify` (JDK 21) | Unit: `Tests run: 41, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 150, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous-release check). `BUILD SUCCESS` | 0 |
| Frontend `npm test` | `Test Files 1 passed (1)`, `Tests 4 passed (4)` | 0 |
| Frontend `npm run build` (`tsc --noEmit` and `vite build`) | `built in 103ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-auth.sh` (after start) | `Register, login, /me and logout work through http://127.0.0.1:8080.`; `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` (after auth check) | `restore_test.marker|1000`; `RESTORE TEST PASSED: every table matches, in 6 seconds.` | 0 |

Totals: 41 unit tests and 150 integration tests passed, 1 skipped (previous release); 4 frontend tests passed. Nothing failed and nothing was left unrun.

Review: the reviewer checked the follow-up and earlier fixes and found no serious defect. Its small findings were fixed in `dd5a546`, `b8e4d3b` and `8bf6dca`; those last fixes were not re-reviewed. Earlier fixes from the first review: a limiter deadlock, a PATCH lock test, scalar coercion, and a cookie override test.

### Decided 2026-12-24

- **Sign-in limits (was open decision a).** Login and register are limited per IP first, then by email and IP together at 5 a minute, then by email at 50 a minute (placeholder).
- **Logout limits (was open decision b).** Logout is limited in its own buckets.
- **Session lifetime (was open decision c).** A session ends 30 days after sign-in as well as after 7 days idle.

Known limit: about 10 addresses, or one IPv6 customer's /64s, can still use up the 50-a-minute email cap.

Defaults in use, to confirm or change:

1. Sessions last 7 days idle and 30 days in total after sign-in.
2. Sign-in limits are 10 a minute per IP, 5 per email and IP, and 50 per email (the planner suggested 30 per IP).
3. Registration reveals that an email is taken, until email verification in Phase 3.
4. Reserved usernames such as `admin` wait for task 4.4.4.

### Still open for 1.2

- CI: needs the remote, a push you approve, and a first run.
- Staging: needs a host and a deploy.


## 1.3 Graph core

Checked on 2026-12-24 at commit `39014a0`, on Windows with local Docker. Working tree: the expected uncommitted `docs/design/` changes (`README.md` and `architecture.md` modified; `decisions/0021` to `0024` untracked), and nothing else. Nothing has been pushed or deployed. CI has not run on these commits.

**Overall: Done locally.** All nine tasks have their code and tests committed, and every test passes in this run. Two later fixes (`a182ac2` and `39014a0`) were not re-reviewed. CI has not run.

| Task | Status | Commits | Evidence from this run |
| --- | --- | --- | --- |
| 1.3.1 Graph records, no framework imports | Done | `c5a1122` | `GraphRecordsTest` 5 passed; `check-graph-core-ban.sh` exit 0 |
| 1.3.2 Reject cycles and name the nodes | Done | `9762c05` | `CycleTest` 9 passed |
| 1.3.3 Terminal goals, every node leads to a goal, sound links | Done | `6027287`, `a182ac2` | `GoalAndEdgeTest` 12 passed (fix `a182ac2` not re-reviewed) |
| 1.3.4 Node and edge limits | Done | `00196ae` | `LimitTest` 5 passed |
| 1.3.5 Levels, critical path, parallel groups | Done | `176ab4e` | `GraphLayersTest` 8 passed; `CriticalPathTest` 9 passed |
| 1.3.6 Reject alternative prerequisite modes | Done | `86867d5` | `PrerequisiteModeTest` 8 passed |
| 1.3.7 Return all failures together, stable order | Done | `bbeb5ec` | `CombinedFailuresTest` 3 passed; `GraphFailureEnvelopeTest` 1 passed (app module) |
| 1.3.8 Unlock evaluation | Done | `be245a8` | `UnlockEvaluatorTest` 11 passed |
| 1.3.9 Property tests on random DAGs | Done | `e59eb54`, `39014a0` | `GraphPropertiesTest` 7 passed (`39014a0` adds a property test, not re-reviewed) |

Per-class counts above add up to 77 graph-core unit tests, plus `GraphFailureEnvelopeTest` in the app module.

Review: the reviewer found no blocking defect. It found one Medium issue, a quadratic edge check, fixed in `a182ac2`, and a property test was added in `39014a0`. Neither fix has been re-reviewed.

Open:
- Re-review of `a182ac2` and `39014a0`.
- Task 1.4.5 should set a request body limit.
- Nothing calls the validator until 1.4.5.
- CI has not run on these commits. The earlier GitHub failure at the ban step on `b02f952` is still unexplained. A Linux container without `unzip` fails the Maven wrapper checksum; GitHub's ubuntu runners should not hit that, but this has not been verified.

### Checks run for package 1.3 (2026-12-24, HEAD `39014a0`)

| Check | Result | Exit |
| --- | --- | --- |
| Backend `./mvnw.cmd -B -ntp verify` from `backend/` (JDK 21, `JAVA_HOME` set) | graph-core unit: `Tests run: 77, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 42, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 150, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous-release check). `BUILD SUCCESS` | 0 |
| Frontend `npm test` | `Test Files 1 passed (1)`, `Tests 4 passed (4)` | 0 |
| Frontend `npm run build` | `built in 236ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with `~/.m2/wrapper/dists/apache-maven-3.9.16/0daed3be.../bin/mvn` | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `powershell -ExecutionPolicy Bypass -File scripts/start.ps1` | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-auth.sh` (after start) | `Register, login, /me and logout work through http://127.0.0.1:8080.`; `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` (after auth check) | `restore_test.marker` 1000 rows matched; `RESTORE TEST PASSED: every table matches, in 4 seconds.` | 0 |

Totals: 77 graph-core and 42 app unit tests passed; 150 integration tests passed, 1 skipped (`MigrationIT`, previous release); 4 frontend tests passed. Nothing failed and nothing was left unrun. The `WARN` log line from `RateLimitIT` during the test run is the deliberate failed-cleanup case, not a failure.

## 1.4 Roadmaps and versions

Checked on 2026-12-25, on Windows with local Docker. Nothing pushed or deployed; CI has not run on these commits.

**Overall: Done locally.**

| Task | Status | Commits | Evidence |
| --- | --- | --- | --- |
| 1.4.1 Tables | Done | `fc05728` | `RoadmapSchemaIT` 21, `MigrationIT` 3 (1 skipped) |
| 1.4.2 Unique constraints | Done | `fc05728` | `RoadmapSchemaIT` 21 |
| 1.4.3 Server keys | Done | `a2654e6`, `7532fe1` | `DraftKeysTest` 13, `DraftIT` 61 |
| 1.4.4 CRUD and soft delete | Done | `8aac49e` | `RoadmapIT` 23 |
| 1.4.5 Draft save and size limits | Done | `01e2aab`, `7532fe1`, `a495afe`, `df75d3e`, `c99e68c`, `8fe668f`, `bcdfcf4` | `DraftIT` 61, `DraftBoundsIT` 16, `BodySizeIT` 19, `FormBodyIT` 5; `check-roadmaps.sh` exit 0 |
| 1.4.6 XP | Done | `fef09fe` | `NodeXpTest` 10, `DraftIT` |
| 1.4.7 Sanitizing and URLs | Done | `e5feb56`, `2089dd6`, `44133db` | `PlainTextTest` 30, `HttpUrlTest` 39 |
| 1.4.8 PRIVATE default | Done | `8aac49e` | `RoadmapIT`, `RoadmapSchemaIT` |
| 1.2.2 follow-up: hostile sign-in input | Done | `5376362` | `AuthIT` 48, `AsciiEmailTest` 18; `check-auth.sh` exit 0 |

### Checks run

| Check | At | Result |
| --- | --- | --- |
| `mvnw.cmd -B -ntp verify` | `5376362` | graph-core 77, app unit 154, integration 303 (1 skipped, previous release); `BUILD SUCCESS` |
| `start.ps1`, `check-auth.sh`, `check-roadmaps.sh` | `5376362` | Healthy; both passed |
| Frontend `npm test`, `npm run build` | `44133db` | 4 passed; built |
| `check-graph-core-ban.sh`, `restore-test.sh` | `44133db` | Passed (later commit changes only sign-in and error handling) |
| actionlint on `ci.yml` | not run | Not installed |

Review: the first pass found a memory exhaustion, a weak concurrency test and a size-limit bypass; rechecks found a form
body parsed before sign-in, two quadratic text paths and an email 500. All are fixed, and the last commit was reviewed
with no defect. In that review's targeted runs `SecurityIT` could not find Docker; it passed in the full run above.

Open:
- About 200 descriptions just under the normalizing threshold cost 4 to 8 seconds of CPU in one signed-in draft save,
  and saves have no rate limit. Add a per-user limit before public exposure.
- Multipart being off has no test.
- Placeholders to confirm: the (P) values in the plan, plus checklist minutes, `language` length and the caps.
- CI (changed `ci.yml` not linted or run) and staging.

## 1.5 Curated catalog and templates

Checked on 2026-12-25, on Windows with local Docker. The 1.5 commits were pushed afterwards; their CI result has not been checked.

**Overall: Partly done.** The mechanism is done; no real template exists, so the catalog is empty.

| Task | Status | Commits | Evidence / what is open |
| --- | --- | --- | --- |
| 1.5.1 Choose goals (Product) | Open, user | | The user adds roadmaps later |
| 1.5.2 Write templates (Product) | Open, user | | Format guide `content/templates.md` (`37a35b4`) |
| 1.5.3 Alternative resources (Product) | Open, user | | The format holds them |
| 1.5.4 Placement rules (Product) | Open, user | | The format holds them |
| 1.5.5 Catalog, system account, API | Done | `8e5a59e`, `069fdee`, `d20b8b3`, `f116612`, `b86f940` | `CatalogSchemaIT` 12, `CatalogIT` 9, `SystemAccountIT` 4, `SystemAccountTwoInstanceIT` 1, `MigrationIT` 4 (1 skipped) |
| 1.5.6 Load template files | Done | `4cc2735`, `7aaa221`, `b28429e`, `2641eed` | `TemplateRulesTest` 88, `TemplateLoaderIT` 30, `TemplateKeysTest` 2, `TemplateSourceTest` 4, `TemplateStartupIT` 2 |
| 1.5.7 Review process | Mechanism done; approvals open, user | `b28429e`, `70c7e2b`, `37a35b4`, `ad37aea` | `TemplateApprovalTest` 13, `ApproveScriptTest` 10, `ShippedTemplatesTest` 3 |

### Checks run

| Check | At | Result |
| --- | --- | --- |
| `mvnw.cmd -B -ntp clean verify` | `b86f940` | graph-core 77, app unit 275, integration 362 (1 skipped, previous release); `BUILD SUCCESS` |
| Frontend `npm test`, `npm run build`; `check-graph-core-ban.sh` | `2641eed` | 4 passed; built; passed |
| `start.ps1`, `check-catalog.sh`, `check-roadmaps.sh`, `check-auth.sh`, `restore-test.sh` | `2641eed` | All passed; catalog 0 approved, 0 listed |

A first full run at `2641eed` failed one test: `SystemAccountIT` found a session left by another class sharing its
database. `b86f940` clears sessions before each test.

Review: no blocker or high finding. Added a deleted-roadmap test, a startup log line and a pre-deploy check for the
system account's name.

Open:
- `check-catalog.sh` has not compared a non-empty catalog; it will with the first approved template.
- At least one approved template is needed before the 1.12 exit gate.

