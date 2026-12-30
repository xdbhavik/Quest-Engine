# Progress

A task is done only with evidence. "Open" lists what is still needed, and from whom.

**CI, checked 2026-12-25.** CI passed on `fe1da9f` (1.5): `backend`, `frontend` and `stack`; `63e9092` and `7ec1c01` passed too.
The one failure was on `b02f952` (1.1), at the `graph-core` rule step, which passes now; its cause was not found. Statements
below that CI has not run or that commits are not pushed predate this.

## Handoff (2026-12-30, 2.6 built): start here

- **2.6 is built, reviewed and verified** on `feature/2.6-preview-acceptance`, local only. It waits for the user's
  approval to push. **Do not start 2.7 before the user says so.** See its section at the end.
- Generation is still off. Before it can be opened: the list in the 2.5 handoff below. The food-wording gap was tested
  again and is **still open** for "Be 45 kg by summer without bread".

## Handoff (2026-12-30, 2.5 finished): superseded

- **2.5 is built, reviewed and verified**, pushed to `feature/2.5-safety-review` with a pull request into `main` that
  the user merges. See its section at the end.
- PR #8 (the `JobStreams` fix) is merged and `main`'s CI is green. `main` is merged into the 2.5 branch; there
  `mvnw verify` gave graph-core 87, unit 1487, integration 1082, 0 failures, 1 skipped.
- **Next package: 2.6**, which needs a plan the user approves.
- Before generation can be opened: the safety policy, a health reviewer, real models and keys, a paid trial of the check
  and the food-wording gap in [record 0051](design/decisions/0051-safety-review.md).

## Handoff (2026-12-29, after 2.4b): superseded

- **2.4 and 2.4b are pushed, each with a pull request**, not merged. 2.4b (`feature/2.4b-own-keys`) is stacked on 2.4
  (`feature/2.4-generation`), so merge 2.4 first. See their sections at the end.
- **Next package: 2.5.** It needs a plan approved by the user, and the user asked not to start it yet.
- PR #4 (islands and trees plan) is merged, and `main` is merged into both branches.
- The shutdown handoff below is done: the user asked to carry on, and answered its open question.

## Handoff (2026-12-29, shutdown): superseded

The user asked to stop after 2.4 and not to start anything else.

- **2.4 is built, reviewed and documented** on `feature/2.4-generation` (local, not pushed; see the 2.4 section at the end).
- **Next:** 2.4b (users' own keys), approved in `prompts/2.4-plan.md`, on its own branch from this one. **Start it only
  when the user says so.**
- **Open question for the user (asked, no answer):** should a call the provider rejects (bad key, no credit, busy) stop
  being costed at its maximum, with a pause before a retry? It changes the approved plan. See record 0048, Known limits.
- PRs #1 to #3 are merged. Pushing and opening a PR for 2.4 wait for the user.
- No real model call, key or spending until the user allows it.
- Found, not fixed: the language pattern in `progress/EnrollRequest` overflows the stack on a 60,000-character value.

The text from here to "Where things stand" is older and superseded where it differs.

## Earlier handoff (2026-12-27)

**2026-12-29: the user added living islands and sakura trees**, backend first
([addendum](project-plan-addendum.md), [design 0050](design/decisions/0050-living-islands.md), C26 to C37). Only
documents changed; nothing is built. The backend is packages 2.9b to 2.9e, after Rest Mode. The real frontend is package
4.12, **blocked** until the user sends their Blender models ([asset list](assets/asset-list.md)) and design details;
public launch waits for gate 4.13. Built screens stay as the test frontend. The open 200-node drawing check of 1.12.6
moves to 4.12.8.

**2026-12-28: the user started Phase 2** (Phase 1 gate items stay open). **2.1 is built and reviewed** (2026-12-29; see the 2.1 section at the end). **2.2 is built and reviewed** on `feature/2.2-goal-matching-cache` (see the 2.2 section at the end); not pushed. Each package now gets its own branch and pull request (user, 2026-12-29); PR #1 (2.1) is merged; PR #2 (2.2) is open.
**2.3 is built and reviewed** on `feature/2.3-allowance-accounting`, stacked on 2.2 (see the 2.3 section at the end); PR #3 is open, PR #2 is merged. **2.4 and 2.4b are approved** (2026-12-29, `prompts/2.4-plan.md`; 2.4b adds users' own keys and is in the implementation plan as C25). PR #3 is merged. 2.4 is being built on `feature/2.4-generation`, then 2.4b on its own branch; fake models only until the user allows a real call.
**Standing rule (user, 2026-12-29):** do not wait for "continue" between packages. Once one is built, reviewed and
documented, go on to the next (new branch, prompt, plan). Wait only for: each plan before code, pushing or opening a
pull request, phase exit gates, scope changes, and the ask-first list.
Nothing after `d1459b5` is pushed, so CI has not run on it. The Phase 1 standing instruction has ended. **Commit messages carry no Claude
`Co-Authored-By` or `Claude-Session` lines** (user, 2026-12-28). Text below about stopping at the gate predates this.

**Stopped at the Phase 1 exit gate (package 1.12). Do not start Phase 2.** The final run on a clean tree at HEAD `a07a2fa` is in the 1.12 section at the end of this file. Every check exited 0. The gate is not passed: 1.12.1 and 1.12.5 are blocked on an approved curated template, 1.12.6 render is not proven on a mid-range laptop, and 1.12.7 waits for team capacity. At the gate the rule is to report every item and wait.

**1.11 and 1.12 are built and pushed to `origin/main` (`529facf..5a24076`); CI passed on `5a24076` (run 52111637500, all three jobs).** Staging does not exist. Nothing is deployed.

**What the user must do.** Each item stays open until you confirm it.

1. Done: `main` was pushed and CI passed.
2. Approve a first curated template, or supply one: goal, template and your approval (1.5.1 to 1.5.4, Product). This unblocks 1.12.1 and 1.12.5.
3. For 1.12.6, supply a mid-range laptop to time the 1 second render, or accept this machine's timings as a proxy.
4. Fill in the team capacity inputs in `docs/design/phase-estimate.md` (1.12.7).
5. Done 2026-12-28: the shared cache (decision 0031) is approved, with safeguards, as implementation plan 2.2. The policy text of 2.2.8 needs a person to write and approve it.
6. Choose a host, managed PostgreSQL and staging (1.1.3, 1.1.4, and the definition of done for every task).
7. Answer the "For the user" points under Open items.

### Where things stand

- 1.1 to 1.11 are built and pass their local checks (sections below). 1.12 was run at the gate: every check passed, and the gate is not passed (see 1.12).
- HEAD and `origin/main` were both `5a24076` after the push of 1.11 and 1.12. Nothing is deployed.
- `origin/main` at `529facf` was pushed earlier and CI passed on it (run 51835963875). Nothing is deployed.
- The local Docker stack is running, started at `a07a2fa` by `scripts/start.ps1` (exit 0).
- Standing instruction (user, 2026-12-25): continue through Phase 1 and stop at the 1.12 gate. The gate is reached and recorded below. Still no push, deploy, cloud resources, spending, secrets, plan-document edits, scope change or dependency neither plan names.
- Docker detection: Testcontainers sometimes reports "Could not find a valid Docker environment" in one test JVM. A rerun usually passes. The user said: if it persists, restart the containers (keep volumes and data) and carry on. It did not occur in the 1.12 run.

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
  `~/.m2/wrapper/dists/apache-maven-3.9.16/*/bin/mvn`. With the default `./mvnw` it fails on this machine before any check
  runs: `Failed to validate Maven distribution SHA-256` (2026-12-27).
- One Maven build at a time. Start the stack with `scripts/start.ps1`; it needs Docker running.
- Run `check-auth.sh` and `restore-test.sh` one after the other, not together.

### Open items

- **1.12, gate not passed (2026-12-27):** 1.12.1 and 1.12.5 need an approved curated template (user). 1.12.6 needs a mid-range laptop for the render (user). 1.12.7 needs team capacity (user). Details in the 1.12 section.
- **1.11 and 1.12:** pushed to `origin/main` (`529facf..5a24076`); CI passed on `5a24076` (run 52111637500, all three jobs); staging does not exist.
- **Decision 0031, settled 2026-12-28:** the shared cache is approved (implementation plan 2.2.2 to 2.2.12); it overrides the project plan, which is not edited.
- **1.12, no reviewer check** of the 1.12 commits is recorded.
- **GitHub CI failure on `b02f952`** at "Prove graph-core rejects Spring and JPA": the cause was not found. The step passes now (see the CI note at the top).
- **1.6, not yet done:** CI has not run the new steps added in `551289e` (the browser builder tests and the roadmap checks). Nothing is pushed; pushing needs the user's approval.
- **1.7, not pushed:** CI has not run `check-enrollments.sh` or the 1.7 tests. Nothing is pushed; pushing needs the user's approval.
- **1.7, low findings fixed but not re-reviewed:** `c192eef` and `6957052`.
- **1.8, not pushed:** CI has not run 1.8. Nothing is pushed; pushing needs the user's approval.
- **1.9, not pushed:** CI has not run 1.9. Pushing needs the user's approval.
- **1.10, not pushed:** CI has not run 1.10. Pushing needs the user's approval.
- **1.10, review gap:** the reviewer checked `b9d0ff7..14822d6` (no defect above low). The two test gaps were closed in `5e5862e`, which is not re-reviewed.
- **For 1.11 (the screen):** a partial session with nothing ticked uses no budget, so the same work is offered again. The screen must say so (decision 0042).
- **For the user, 1.10:** decision 0042 differs from the plans in a third empty reason (`NOT_IN_TODAYS_QUEUE`) and in the change to 1.7's pacing. Confirm or change.
- **1.9.5, open, for the user:** alert delivery needs a host and Prometheus. Until then the mismatch is an ERROR log and a counter only (`docs/runbooks/xp-reconciliation.md`).
- **1.9, review gaps:** `f59a8d6` (fix to the script-cleanup finding in `7edc0a2`) is not re-reviewed. `133358e` and `7408ebe` (1.9.4) have no reviewer check; the plan did not ask for one.
- **For the user, 1.8:** `POST /api/enrollments/{id}/nodes/{nodeKey}/abandon` was added (`ProgressController`), though the project plan's endpoint list has no such endpoint. Confirm it or ask for it to be removed.
- **1.8 review gaps:** the reviewer's test gaps were closed in `618cb86`, which has not been re-reviewed.
- **1.6.7, browser Back:** now exercised by `builder.e2e.ts` ('Back with unsaved changes in the editor asks first', passed in the 1.12 run). The eight fix commits `d8a9c14..1008e43` are not re-reviewed.
- **From 1.1, for the user:** choose a host, then managed PostgreSQL, staging, rolling deploys and daily backups with a
  restore test.
- **Placeholders to confirm:** default daily budget, all rate limits including `auth-per-email`, session lifetimes, and
  the 1.4 caps and size limits marked (P) in the plan.
- **1.11:** pushed to `origin/main` (`529facf..5a24076`); CI passed on `5a24076` (run 52111637500, all three jobs).
- **For the user, 1.11:** the `criticalPath` field (`086c18e`), roadmap rename and delete (`11a5e41`) and the abandon screen
  (`5ecbee2`) are in no 1.11 task. Confirm them or ask for removal.
- **For the user, 1.11.4:** the plan says four node states; the screen shows a fifth, CREDITED. Confirm or change.
- **For the user, 1.11.8:** no screen-reader check was done; keyboard and ARIA are covered by unit tests only.
- **For the user, 1.11.10:** the account budget is editable only on the enrollment form.
- **1.11, review gap:** the three low findings from `8efb3e4` were fixed in `9986602`, `9fe72d1` and `03a0bff`; not re-reviewed.
- **1.11, flaky test:** `frontend/src/editor/leaving.test.tsx` "stops warning once saved" failed once in an earlier run, then
  passed six times. It passed in the final run. The cause is not found.
- **1.11, `check-builder.sh`** can delete rate-limit buckets created during the run.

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

## 1.6 Manual builder

Checked on 2026-12-25 at HEAD `1008e43`, on Windows with local Docker. Nothing pushed or deployed; CI has not run the new steps.

**Overall: Done locally.** The real browser Back button (1.6.7) is now exercised by `builder.e2e.ts`, which passed in the 1.12 run. The eight
fix commits `d8a9c14..1008e43` are not re-reviewed.

The ten build commits, in plan order, are: 1 `0a8ad51`, 2 `3f6616f`, 3 `a40b686`, 4 `032fb35`, 5 `eabff24`, 6 `8ca5a66`,
7 `2dda277`, 8 `1b56f40`, 9 `097b860`, 10 `551289e`. Plan and prompt: `9b1915d`, `3d33138`, `7b9e88f`, `ba0351f`.

| Task | Status | Commits | Evidence from this run / open |
| --- | --- | --- | --- |
| 1.6.1 Edit Mode toggle on the canvas | Done | `a40b686` | `frontend/src/editor/RoadmapPage.test.tsx`, `editor/layout.test.ts` (frontend 109 passed, below) |
| 1.6.2 Add, edit, delete nodes; draw and remove prerequisites; required goals | Done | `eabff24`, `2dda277` | `editor/editing.test.tsx`, `editor/linking.test.tsx`; `check-builder.sh`: "a link is drawn by dragging, and removed by selecting it" passed |
| 1.6.3 Checklist items and resources, with reordering | Done | `8ca5a66` | `editor/items.test.tsx` |
| 1.6.4 Browser mirrors the server gates | Done | `032fb35` | `editor/gates.test.ts`; backend `GraphCasesTest` 21 passed (shared cases) |
| 1.6.5 Server errors land on nodes; edits kept through 409, 401, lost network | Done | `1b56f40` | `editor/save.test.tsx`; `check-builder.sh`: "two tabs: a later save keeps its edits, and either side can be chosen" passed |
| 1.6.6 Same actions through forms, keyboard only | Done | `eabff24` | `editor/editing.test.tsx`; `check-builder.sh`: "a roadmap is built with the keyboard alone" passed |
| 1.6.7 Warn before leaving with unsaved changes | Done | `097b860` | `editor/leaving.test.tsx`. Browser Back now exercised by `builder.e2e.ts`, passed in the 1.12 run
| GET /roadmaps (own, not deleted, login required, bounded) | Done | `0a8ad51`, `3f6616f` | `RoadmapListIT` 10 passed; `RoadmapList.test.tsx`, `SignIn.test.tsx`; `check-roadmaps.sh` exit 0 |
| Browser build, save, reload, edit; CI step; design record | Done | `551289e` | `check-builder.sh` 4 passed. Open: CI has not run it |
| Review fixes | Done, not re-reviewed | `d8a9c14`, `14c93aa`, `82ee4c5`, `6d18039`, `54c4259`, `0dca5db`, `d05bc1c`, `1008e43` | All checks below ran after them. Open: the reviewer has not re-checked them |

### Checks run for package 1.6 (2026-12-25, HEAD `1008e43`)

Run in this order, on a clean tree at HEAD. Nothing was skipped.

| Check | Result | Exit |
| --- | --- | --- |
| Backend `.\mvnw.cmd -B -ntp verify` from `backend/` (JDK 21, `JAVA_HOME` set) | graph-core unit: `Tests run: 77, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 296, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 373, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous release). `BUILD SUCCESS`. No Docker error this run | 0 |
| Frontend `npm test` | `Test Files 14 passed (14)`, `Tests 109 passed (109)` | 0 |
| Frontend `npm run build` | `built in 87ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `4 passed (6.5s)` (Playwright, chromium) | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (last of the four) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` | `restore_test.marker|1000|...`; `RESTORE TEST PASSED: every table matches, in 3 seconds.` | 0 |

Totals: 77 graph-core and 296 app unit tests passed; 373 integration tests passed, 1 skipped (`MigrationIT`, previous
release); 109 frontend tests passed; 4 browser tests passed. Nothing failed and nothing was left unrun.

Review: the reviewer checked commits 1, 2, 6 and 8 and `097b860`. No blocker or high finding. Its 9 lower findings were fixed
in `d8a9c14..1008e43`; those fixes were not re-reviewed.

Open:
- Real browser Back (1.6.7) is exercised by `builder.e2e.ts`, which passed in the 1.12 run.
- The eight fix commits `d8a9c14..1008e43` have not been re-reviewed.
- CI has not run the new steps from `551289e`. Pushing needs the user's approval.

## 1.7 Placement, personalization and enrollment

Checked on 2026-12-25 at HEAD `6957052`, on Windows with local Docker. Nothing pushed or deployed; CI has not run these commits.

**Overall: Done locally.** All eight tasks have their code and tests committed, and every check below passed.

The commits, from `git log origin/main..HEAD`: package prompt and approval `1739ff4`, `5cd6ed4`, `af1f9fc`; build commits `36ad688` (1.7.1), `1a72bc4` (1.7.3, 1.7.6), `b2a7085` (1.7.5), `b63eb2f` (1.7.2 to 1.7.4), `4056ccc` (1.7.7), `043a83d` (1.7.8), `34e474f` (two-learner proof, CI step, design docs); review fixes `c192eef` and `6957052`.

| Task | Status | Commits | Evidence from this run / open |
| --- | --- | --- | --- |
| 1.7.1 Enrollment, progress and placement-credit tables, pinned version | Done | `36ad688` | `EnrollmentSchemaIT` 13 passed; `MigrationIT` 5 (1 skipped, previous release) |
| 1.7.2 `POST /roadmaps/{id}/enroll`, pin the version without copying | Done | `b63eb2f` | `EnrollIT` 32 passed (pinning, stale version, races, 404s, no partial writes). `EnrollmentApiTest` is the abstract base, not run itself |
| 1.7.3 Placement credits first, then AVAILABLE and LOCKED | Done | `1a72bc4` | `PlacementTest` 6 passed |
| 1.7.4 Placement credit earns no XP, activity or bonus | Done | `b63eb2f`, `c192eef` | `EnrollIT` 32 passed, including "a confirmed prerequisite is credited first and earns nothing" (`total_xp` 0) |
| 1.7.5 Pacing across the daily budget, shortfall offered | Done | `b2a7085`, `6957052` | `PacingTest` 9 passed |
| 1.7.6 Resource selection against the learner's constraints | Done | `1a72bc4` | `ResourceSelectionTest` 9 passed |
| 1.7.7 Reschedule with the same deterministic rules | Done | `4056ccc` | `EnrollmentUpdateIT` 17 passed (including concurrent PATCH) |
| 1.7.8 `GET /enrollments` and `GET /enrollments/{id}` with node states | Done | `043a83d` | `EnrollmentReadIT` 10 passed |
| Two learners with different plans on one roadmap | Done | `34e474f` | `TwoLearnersIT` 1 passed |
| `check-enrollments.sh` in CI | Done locally | `34e474f` | Script passed (below). CI has not run it |

### Checks run for package 1.7 (2026-12-25, HEAD `6957052`)

Run in this order, one after another, on a clean tree at HEAD. Nothing was skipped.

| Check | Result | Exit |
| --- | --- | --- |
| Backend `.\mvnw.cmd -B -ntp verify` from `backend/` (JDK 21, `JAVA_HOME` set) | graph-core unit: `Tests run: 77, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 320, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 447, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous release). `BUILD SUCCESS`. No Docker failure this run | 0 |
| Frontend `npm test` | `Test Files 14 passed (14)`, `Tests 109 passed (109)` | 0 |
| Frontend `npm run build` | `built in 155ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` (stderr not redirected) | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `4 passed (7.5s)` (Playwright, chromium) | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-enrollments.sh` | `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule and abandon work through http://127.0.0.1:8080.` | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (last of the five) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` | `restore_test.marker|1000|...`; `RESTORE TEST PASSED: every table matches, in 4 seconds.` | 0 |

Totals: 77 graph-core and 320 app unit tests passed; 447 integration tests passed, 1 skipped (`MigrationIT`, previous
release); 109 frontend tests passed; 4 browser tests passed. Nothing failed and nothing was left unrun.

Review: the reviewer checked `36ad688`, `b63eb2f`, `043a83d`, `4056ccc` and `b2a7085`. No blocker, high or medium finding.
Two low findings were fixed in `c192eef` and `6957052`; those fixes were not re-reviewed.

Open:
- CI has not run these commits, including `check-enrollments.sh`. Pushing needs the user's approval.
- For 1.8: uncredited nodes have no progress row and must be handled; credited nodes must give 409 (`EnrollmentService`, around line 157).

## 1.8 Progress engine

Checked on 2026-12-25 at HEAD `618cb86`, on Windows with local Docker. Nothing pushed or deployed; CI has not run these commits.

**Overall: Done locally.** All seven tasks are done. 1.8.2's XP write (step 4) was added in 1.9.2 (`f1a13a8`) at the
seam in `ProgressService.complete`; the 1.9 section has the evidence.

The build commits, from `git log` in plan order: `4ebdd6b` (1.8.2, 1.8.4), `ae00eba` (1.8.5, 1.8.6), `b1b2283` (1.8.1,
1.8.3), `3ab2040` (1.8.2, 1.8.7), `3c99939` (1.8.5 to 1.8.7), `ed4aa27` (1.8.4), `c482d1b` (1.8.4, 1.8.6, with the stack
check and docs), `618cb86` (review test gaps). Plan and prompt: `2dfd8a5`, `8b4cba1`, `be3dd52`.

| Task | Status | Commits | Evidence from this run / open |
| --- | --- | --- | --- |
| 1.8.1 Start and abandon | Done | `b1b2283`, `ae00eba` | `NodeStartIT` 32 passed; `TransitionsTest` 29 passed. Approved difference: abandon gives LOCKED if prerequisites no longer hold (plan says AVAILABLE) |
| 1.8.2 Completion as one transaction | Done | `4ebdd6b`, `3ab2040`, `f1a13a8` (step 4, XP) | `NodeCompletionIT` 14 passed (lock, repeat completion, successors, enrollment status); `ActivityLogIT` 5 passed; `MigrationIT` 6 (1 skipped, previous release). XP write: `XpAwardIT` 14 passed at `f59a8d6` (see 1.9) |
| 1.8.3 409 for illegal transitions, state in `details` | Done | `b1b2283`, `618cb86` | `NodeStartIT` 32 and `TransitionsTest` 29 passed, including the refusal cases added in `618cb86` |
| 1.8.4 Idempotent checklist `PUT`, LOCKED refused, activity for 5+ minutes | Done | `4ebdd6b`, `ed4aa27`, `c482d1b` | `ChecklistIT` 14 passed; `ActivityLogIT` 5 passed |
| 1.8.5 Reopen: downstream LOCKED or flagged | Done | `ae00eba`, `3c99939` | `NodeReopenIT` 8 passed; `TransitionsTest` 29 passed |
| 1.8.6 Clear the flag when the prerequisite is completed again | Done | `ae00eba`, `3c99939`, `c482d1b` | `NodeReopenIT` 8 passed; `TransitionsTest` 29 passed |
| 1.8.7 Enrollment COMPLETED; recompute on goal reopen | Done | `3ab2040`, `3c99939` | `NodeCompletionIT` 14 passed; `NodeReopenIT` 8 passed. Approved difference: a goal reopen can be refused with 409 if a newer enrollment is live |
| `POST .../nodes/{nodeKey}/abandon` | Added, not in plan | `b1b2283` | Exists in `ProgressController`; the project plan's endpoint list has no such endpoint. For the user to confirm |

### Checks run for package 1.8 (2026-12-25, HEAD `618cb86`)

Run in this order, one after another, on a clean tree at HEAD. Nothing was skipped; the backend was rerun once after a Docker failure.

| Check | Result | Exit |
| --- | --- | --- |
| Backend `mvnw.cmd -B -ntp verify` from `backend/` (JDK 21, `JAVA_HOME` set) | graph-core unit: `Tests run: 77, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 349, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 521, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous release). `BUILD SUCCESS`, total 02:00 min. The first attempt failed with `Could not find a valid Docker environment` (one JVM; `CatalogIT`, `CatalogSchemaIT`, `DraftBoundsIT` and others errored). Docker was up, the rerun passed | 0 (rerun) |
| Frontend `npm test` | `Test Files 14 passed (14)`, `Tests 109 passed (109)` | 0 |
| Frontend `npm run build` | `built in 167ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` (stderr not redirected) | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `4 passed (7.8s)` (Playwright, chromium) | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-enrollments.sh` | `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress and abandon work through http://127.0.0.1:8080.` | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (last of the five) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` | `restore_test.marker|1000|...`; `RESTORE TEST PASSED: every table matches, in 3 seconds.` | 0 |

Totals: 77 graph-core and 349 app unit tests passed; 521 integration tests passed, 1 skipped (`MigrationIT`, previous
release); 109 frontend tests passed; 4 browser tests passed. Nothing failed.

Note: an earlier backend run in this session, logged at 14:31, showed `Tests run: 296` (unit) and `373` (integration) with
`BUILD SUCCESS`, but its exit code was not captured and its wrapper call had a path error, so it is not cited. The
unexplained difference in counts is open.

Review: the reviewer checked `4ebdd6b`, `b1b2283`, `3ab2040`, `3c99939` and `ed4aa27`. No defect above low; only test
gaps, which were closed in `618cb86`. `618cb86` has not been re-reviewed.

Open:
- CI has not run 1.8. Pushing needs the user's approval.
- The `abandon` endpoint is not in the project plan's endpoint list; the user to confirm.

## 1.9 XP ledger, levels and reconciliation

Checked on 2026-12-25 at HEAD `f59a8d6`, on Windows with local Docker. Nothing pushed or deployed; CI has not run these commits.

**Overall: Partly done.** Tasks 1.9.1 to 1.9.4 are done locally. 1.9.5 is partly done: the daily job, ShedLock, the mismatch
log and counter, and the last-success gauge are built and tested. Alert delivery needs a host and Prometheus.

The build commits, from `git log` in order: `a1cd84e` (1.9.1), `f1a13a8` (1.9.2, 1.8.2), `152da35` (1.9.3), `133358e` and
`7408ebe` (1.9.4), `1fb4874` (1.9.5), `7edc0a2` (1.9.1 and 1.9.5: stack check, decision 0041, runbook, design docs),
`f59a8d6` (1.9.5, last-success gauge). Plan and prompt: `458192f`, `934ff74`, `b8ace2b`.

| Task | Status | Commits | Evidence from this run / open |
| --- | --- | --- | --- |
| 1.9.1 Append-only XP ledger (V9, triggers, unique key, test helper) | Done | `a1cd84e`, `7edc0a2` | `XpLedgerSchemaIT` 10 passed; `MigrationIT` 7 (1 skipped, previous release). Reviewer checked `a1cd84e` |
| 1.9.2 Node XP on the first completion; `users.total_xp` and daily XP | Done | `f1a13a8` (with 1.8.2 step 4) | `XpAwardIT` 14 passed; `NodeCompletionIT` 14; `ActivityLogIT` 5. Reviewer checked `f1a13a8` |
| 1.9.3 Tier and roadmap bonuses | Done | `152da35` | `XpAwardIT` 14 (bonus cases added in `152da35`). Reviewer: no defect in `152da35` |
| 1.9.4 Level on read; `xp` in `GET` and `PATCH /api/me`; `Level` in identity | Done | `133358e`, `7408ebe` | `LevelTest` 11 passed; `MeIT` 33 passed; `AuthIT` 48 passed. No reviewer check on these two commits |
| 1.9.5 Daily reconciliation job, ShedLock, V10, runbook | Partly done | `1fb4874`, `f59a8d6`, `7edc0a2` | `XpReconciliationIT` 5 passed; `XpReconciliationTest` 2 passed; `XpReconciliationScheduleIT` 1 passed. Open: alert delivery needs a host and Prometheus (user). Reviewer checked `1fb4874`; its one low finding (script cleanup, `7edc0a2`) is fixed in `f59a8d6`, not re-reviewed |

ShedLock (`shedlock-spring`, `shedlock-provider-jdbc-template`) is in the pom and `V10__shedlock.sql`. The plan left its
Boot 3.5 version unchecked; the build resolved it and the tests ran with it, and no separate version check was made.

### Checks run for package 1.9 (2026-12-25, HEAD `f59a8d6`)

Run in the order asked, one after another, on a clean tree at HEAD (`git status` empty before the run). Two backend
attempts failed with `Could not find a valid Docker environment`, so the backend ran a third time, after the other checks.
Docker Desktop was up (`docker info` answered). The containers were not restarted, because the third run passed.
`C:\Users\Admin\.testcontainers.properties` (outside the repo) pins `docker.client.strategy` to
`NpipeSocketClientProviderStrategy`. It was not changed, and it is not confirmed as the cause.

| Check | Result | Exit |
| --- | --- | --- |
| Backend `.\mvnw.cmd -B -ntp verify` from `backend/` (JDK 21, `JAVA_HOME` set), attempt 1 | `Tests run: 550, Failures: 0, Errors: 540, Skipped: 0`; `Could not find a valid Docker environment` in the integration tests; `BUILD FAILURE` | 1 |
| Backend, attempt 2 (same command) | Same: `Tests run: 550, Failures: 0, Errors: 540`; same Docker message; `BUILD FAILURE` | 1 |
| Backend, attempt 3 (same command) | graph-core unit: `Tests run: 77, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 362, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 553, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous release). `BUILD SUCCESS`, 02:36 min. No Docker message | 0 |
| Frontend `npm test` | `Test Files 14 passed (14)`, `Tests 109 passed (109)` | 0 |
| Frontend `npm run build` | `built in 254ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` (stderr not redirected) | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `4 passed (8.9s)` (Playwright, chromium) | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-enrollments.sh` | `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress and abandon work through http://127.0.0.1:8080.` | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (last of the five) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` | `restore_test.marker|1000|...`; `RESTORE TEST PASSED: every table matches, in 4 seconds.` | 0 |

Totals: 77 graph-core and 362 app unit tests passed; 553 integration tests passed, 1 skipped (`MigrationIT`, previous
release); 109 frontend tests passed; 4 browser tests passed. Nothing failed in the final backend run. The two failed
attempts are reported above and were not counted as passes.

Review: the reviewer checked `a1cd84e`, `f1a13a8`, `1fb4874` and the script cleanup (`7edc0a2`). `152da35` has no defect.
The script-cleanup finding (one low) is fixed in `f59a8d6`, which is not re-reviewed.

Open:
- CI has not run 1.9. Pushing needs the user's approval.
- 1.9.5 alert delivery (user: a host and Prometheus).
- `f59a8d6` not re-reviewed; `133358e` and `7408ebe` have no reviewer check.

## 1.10 Daily queue

Checked on 2026-12-26 at HEAD `5e5862e`, on Windows with local Docker. Clean tree at HEAD before the run. Nothing pushed or deployed; CI has not run these commits.

**Overall: Done locally.** All six tasks have code and tests committed, and every check below passed in this run. Decision: `design/decisions/0042-daily-queue.md` (in `2ff8dec`).

The commits, from `git log` in order: `b9d0ff7` (1.10.1, 1.10.6), `052bddb` (1.10.2, 1.10.3), `9e77872` (1.10.1, 1.10.2), `2b1e69b` (1.10.1 to 1.10.5), `14822d6` (1.10.5), `2ff8dec` (1.10.1, 1.10.4 to 1.10.6: stack check, decision 0042, design docs), `5e5862e` (rounding test and read-consistency test, review gaps). Plan and prompt: `0d43827`, `ab1855b`, `e8699c8`.

| Task | Status | Commits | Evidence from this run / open |
| --- | --- | --- | --- |
| 1.10.1 Rank AVAILABLE and IN_PROGRESS work across enrollments (score 3, 2, 1) | Done | `b9d0ff7`, `9e77872`, `2b1e69b` | `DailyRankingTest` 10 passed, including `theScoreWeighsPathUrgencyAndBeingStarted` and `theLongerPathComesFirstAndAStartedNodeMovesUp`; `DailyIT` 18 passed; `check-enrollments.sh` passed |
| 1.10.2 Fill the remaining minutes of the one account budget; ties by estimate, then key | Done | `052bddb`, `9e77872`, `2b1e69b` | `WorkMinutesTest` 6 passed; `PacingTest` 11 passed; `DailyRankingTest` `whatFitsIsTakenInOrderAndTheRestPassedOver` and `tiesGoToFewerMinutesThenTheSmallerKeyThenTheSmallerEnrollment`; `DailyIT` `oneAccountBudgetIsSharedAndTheEnrollmentMinutesOnlyChangeUrgency` |
| 1.10.3 Timed partial session when a node is larger than the budget; a partial session does not complete the node | Done | `052bddb`, `2b1e69b` | `DailyRankingTest` `aNodeThatExactlyFitsIsNotPartial` and `theHighestPassedOverNodeFillsWhatIsLeftAsAPartialSessionListedLast`; `DailyIT` `aPartialSessionIsListedLastAndWritesNothing`. Note for 1.11: a partial session with nothing ticked uses no budget |
| 1.10.4 Distinct empty states: spent budget and no eligible work | Done | `2b1e69b`, `2ff8dec` | `DailyIT` asserts `BUDGET_SPENT` and `NO_ELIGIBLE_WORK`; `check-enrollments.sh` asserts `"emptyReason":"NO_ELIGIBLE_WORK"` over the stack. Third reason `NOT_IN_TODAYS_QUEUE` is outside the plan (see Open) |
| 1.10.5 `GET /me/daily`; `GET /enrollments/{id}/daily` filters the same queue | Done | `2b1e69b`, `14822d6`, `2ff8dec` | `DailyIT` 18 passed, including `anEnrollmentsViewIsItsPartOfTheSameQueue` and `anEnrollmentsViewSaysWhyItIsEmpty`; `DailyMidnightIT` 1 passed; `check-enrollments.sh` checks both endpoints |
| 1.10.6 Deterministic ranking: the same input always gives the same order | Done | `b9d0ff7`, `2ff8dec`, `5e5862e` | `DailyRankingTest` `theOrderNeverDependsOnTheOrderOfTheInput` and `roundingErrorDoesNotDecideTheOrder` (made to bite in `5e5862e`); `DailyIT` `theSameDataAlwaysGivesTheSameQueue` and `aCompletionCommittedDuringTheReadIsNotSeenByIt` (added in `5e5862e`) passed |

### Measured daily timings (`check-enrollments.sh`, 5 enrollments of 200 nodes, against the 300 ms p95 of 1.12.6)

| Endpoint | Median | p95 | Slowest |
| --- | --- | --- | --- |
| `GET /api/me/daily` | 43 ms | 63 ms | 94 ms |
| `GET /api/enrollments/{id}/daily` | 42 ms | 48 ms | 52 ms |

Both are under the 300 ms p95 bound. The script line: `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress, the daily queue and abandon work through http://127.0.0.1:8080.`

### Checks run for package 1.10 (2026-12-26, HEAD `5e5862e`)

Run in this order, one after another, on a clean tree at HEAD. Nothing was skipped. No Docker failure occurred, so no rerun was needed.

| Check | Result | Exit |
| --- | --- | --- |
| Backend `.\mvnw.cmd -B -ntp verify` from `backend/` (JDK 21, `JAVA_HOME` set) | graph-core unit: `Tests run: 87, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 370, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 573, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous release). `BUILD SUCCESS`, `Total time: 02:23 min`. 0 "Could not find a valid Docker environment" messages | 0 |
| Frontend `npm test` | `Test Files 14 passed (14)`, `Tests 109 passed (109)` | 0 |
| Frontend `npm run build` | `built in 169ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` (stderr not redirected) | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `4 passed (7.4s)` (Playwright, chromium) | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-enrollments.sh` | `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress, the daily queue and abandon work through http://127.0.0.1:8080.`; timings above | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (last of the five) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` | `restore_test.marker|1000|a367bb6bd5ea4a28e8b96e7c04b045ce`; `RESTORE TEST PASSED: every table matches, in 3 seconds.` | 0 |

Totals: 87 graph-core and 370 app unit tests passed; 573 integration tests passed, 1 skipped (`MigrationIT`, previous release); 109 frontend tests passed; 4 browser tests passed. Nothing failed and nothing was left unrun. The counts are higher than 1.9's (77, 362, 553) by the 1.10 tests.

Review: the reviewer checked `b9d0ff7..14822d6`. No defect above low. The two test gaps were closed in `5e5862e`, which is not re-reviewed.

Open:
- CI has not run 1.10. Pushing needs the user's approval.
- `5e5862e` not re-reviewed.
- Decision 0042 differs from the plans (third empty reason; the change to 1.7's pacing). For the user to confirm.
- 1.11 screen: a partial session with nothing ticked uses no budget, so the screen must say so.

## 1.11 Frontend

Checked on 2026-12-27 at HEAD `03a0bff`, on Windows with local Docker. Clean tree at HEAD before the run (`git status` empty). Nothing pushed or deployed; CI has not run these commits.

**Overall: Done locally.** All ten tasks have code and tests committed, and every check below passed in the final run. The Docker failure in the first backend run was rerun once and passed. The three low findings from `8efb3e4` are fixed but not re-reviewed.

The commits, oldest first, from `git log origin/main..HEAD`: `dfa1b24` (prompt), `ba10bab` (plan), `086c18e` (1.11.4), `1fb7d77` (1.11.1), `fe02351` (1.11.2), `11a5e41` (1.11.2), `a412349` (1.11.10), `4197f29` (1.11.5, 1.11.7), `5ecbee2` (1.11.10), `663110d` and `73fd44e` (1.11.1, cache races), `2321046` (1.11.3), `f8117c3` (1.11.3, 1.11.4, 1.11.7), `60de27a` (1.11.8), `348b0a8` (1.11.10), `8efb3e4` (1.11.1), `5e75cbc` (1.11.10), `7a40f8e` (1.11.6), `b8951f2` (1.11.9), `61a5105` (1.11 end-to-end tests and frontend docs), `9986602` (1.11.9), `9fe72d1` (1.11.10), `03a0bff` (1.11.5).

| Task | Status | Commits | Evidence from this run / open |
| --- | --- | --- | --- |
| 1.11.1 App shell, routing, auth pages, query cache | Done | `1fb7d77`, `663110d`, `73fd44e`, `8efb3e4`, `61a5105` | `check-auth.sh` `AUTH CHECK PASSED` (register, login, `/me`, logout through the stack). Unit: `Shell.test.tsx`, `Session.test.tsx`, `SignIn.test.tsx`, `router.test.tsx`, `late.test.tsx`, `api.test.ts` (in the 236 passed). Reviewer's cache races fixed and rechecked |
| 1.11.2 Dashboard and catalog | Done | `fe02351`, `11a5e41` | `Dashboard.test.tsx` (level, queue, active quests, both ways to start; catalog list). `check-roadmaps.sh` `ROADMAP CHECK PASSED` (create, save, read, delete). `check-catalog.sh` passed with 0 approved versions and 0 entries, so the catalog was not exercised with data (1.5 content is the user's). Roadmap rename and delete are for the user (Open) |
| 1.11.3 Skill Tree as SVG, layout in a Web Worker | Done | `2321046`, `f8117c3`, `61a5105` | `useLayout.test.tsx` 'places 200 nodes and 1,000 links without two nodes on one spot'; build emits `layout.worker` chunk; `builder.e2e.ts` 200 steps and 1000 links drawn, median 295 ms (Playwright) |
| 1.11.4 Four node states with distinct styles; dim inactive branches; critical path | Done | `086c18e`, `f8117c3` | `SkillTree.test.tsx` 'tells each state by icon, word and border class, and marks the rest in words' and 'thickens the critical path and dims the links into locked steps'. For the user: CREDITED is a fifth state; `criticalPath` field is in no 1.11 task |
| 1.11.5 Side drawer: checklist, estimate, resources, node actions | Done | `4197f29`, `03a0bff` | `EnrollmentPage.test.tsx` 'opens a step in the drawer and closes it with Escape, giving the focus back' and 'asks before reopening a completed step'; `SkillTree.test.tsx` 'opens a step in the drawer by clicking it' |
| 1.11.6 Daily Quest view: budget used and left, partial sessions, empty states | Done | `7a40f8e`, `61a5105` | `DailyPage.test.tsx` 'shows the budget and the sessions, with what a partial one means', 'says why the queue could not be read', 'the bar stops at full when more than the budget was spent'. `check-enrollments.sh` checks the daily API (below) |
| 1.11.7 List mode, a full alternative, default on narrow screens | Done | `4197f29`, `f8117c3` | `SkillTree.test.tsx` 'starts with the graph on a wide screen, and with the list on a narrow one', 'lets the learner switch between the two', 'lists the steps when the graph cannot be drawn' |
| 1.11.8 Keyboard navigation of the graph; ARIA labels per state | Done | `60de27a`, `61a5105` | `SkillTree.test.tsx` 'names each step with its state and what it needs', 'is one tab stop, and the arrow keys move along links and within a column', 'keeps the page still for an arrow that leads nowhere'. No screen-reader check (Open) |
| 1.11.9 Optimistic completion, rollback on error | Done | `b8951f2`, `9986602`, `61a5105` | `optimistic.test.tsx` 'a completion shows at once, with what it unlocks', 'a tick shows at once and is taken back when refused', 'one change at a time, also after the page was left and opened again'; `leaving.test.tsx` 'stops warning once saved, but not if the save fails' |
| 1.11.10 Enrollment flow: level, budget, target date, constraints, shortfall | Done | `a412349`, `5ecbee2`, `348b0a8`, `5e75cbc`, `9fe72d1` | `EnrollPage.test.tsx` 'names the field the server refused', 'keeps a saved budget when the page was left before the answer', 'never sends an untouched account budget back over a newer one'; `Schedule.test.tsx` 'reports a shortfall and offers the later date and the goals that fit', 'abandons only once confirmed'. Account budget is editable only on the enrollment form (For the user) |

### Measured timings (`check-enrollments.sh`, 5 enrollments of 200 nodes)

| Endpoint | Median | p95 | Slowest |
| --- | --- | --- | --- |
| `GET /api/me/daily` | 36 ms | 46 ms | 74 ms |
| `GET /api/enrollments/{id}/daily` | 36 ms | 41 ms | 43 ms |

### Checks run for package 1.11 (2026-12-27, HEAD `03a0bff`)

Run in the order listed, one after another, on a clean tree at HEAD. Nothing was skipped.

| Check | Result | Exit |
| --- | --- | --- |
| Backend `.\mvnw.cmd verify` from `backend/` (JDK 21, `JAVA_HOME` set), run 1 | Failed on Docker: 9 `Could not find a valid Docker environment` messages (Testcontainers). Graph-core unit `Tests run: 87, Failures: 0, Errors: 0, Skipped: 0`; app unit `Tests run: 370, Failures: 0, Errors: 0, Skipped: 0`; integration `Tests run: 573, Failures: 0, Errors: 554, Skipped: 0`; `BUILD FAILURE` in failsafe. Not a code failure | 1 |
| Backend, run 2 (rerun for the Docker failure) | Graph-core `Tests run: 87, Failures: 0, Errors: 0, Skipped: 0`; app `Tests run: 370, Failures: 0, Errors: 0, Skipped: 0`; integration `Tests run: 576, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, 1 of 7 in that class); `BUILD SUCCESS`, `Total time: 02:09 min`; 0 Docker messages | 0 |
| Frontend `npm test` | `Test Files 29 passed (29)`, `Tests 236 passed (236)` | 0 |
| Frontend `npm run build` (`tsc --noEmit && vite build`) | `✓ built in 218ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with default `./mvnw` | Failed before any check: `Error: Failed to validate Maven distribution SHA-256, your Maven distribution might be compromised.` | 1 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven binary `~/.m2/wrapper/dists/apache-maven-3.9.16/*/bin/mvn` | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` (stderr not redirected) | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `10 passed (12.8s)` (Playwright, chromium) | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-enrollments.sh` | `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress, the daily queue and abandon work through http://127.0.0.1:8080.`; timings above | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (last of the five) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` | `restore_test.marker|1000|54c0ad9c019290206b6f53d3da985ecb`; `RESTORE TEST PASSED: every table matches, in 3 seconds.` | 0 |

Totals: 87 graph-core and 370 app unit tests passed; 576 integration tests run, 575 passed, 1 skipped (`MigrationIT`); 236 frontend tests passed in 29 files; 10 browser tests passed. Nothing failed in the final runs. The one failed backend run and the one failed graph-core run with the default wrapper are recorded above with their causes.

Review: the reviewer checked `086c18e`, `1fb7d77`, `a412349`, `4197f29`, `b8951f2`, `61a5105` (cleanup) and `8efb3e4`. The two cache races in `1fb7d77` were fixed in `663110d` and `73fd44e` and rechecked. Three late-callback and budget findings were fixed in `348b0a8`, `8efb3e4` and `5e75cbc`. The three low findings from `8efb3e4` were fixed in `9986602`, `9fe72d1` and `03a0bff`; not re-reviewed.

Open:
- CI has not run 1.11. Pushing needs the user's approval.
- For the user: the `criticalPath` field, roadmap rename and delete, and the abandon screen are in no 1.11 task text.
- For the user: CREDITED is a fifth node state (1.11.4 says four).
- For the user: no screen-reader check (1.11.8). Real browser Back is now exercised (`builder.e2e.ts`, 1.12 run).
- For the user: the account budget is editable only on the enrollment form.
- `leaving.test.tsx` "stops warning once saved" failed once in an earlier run, then passed six times; it passed here. Cause not found.
- `check-builder.sh` can delete rate-limit buckets created during the run.
- `check-graph-core-ban.sh` needs the Maven binary argument on this machine (default `./mvnw` fails its SHA-256 check).


## 1.12 Exit gate

Checked on 2026-12-27 at HEAD `a07a2fa`, on Windows with local Docker. Clean tree at HEAD before the run (`git status` empty). The checks ran one after another, and none was repeated. Nothing pushed or deployed; CI and staging have not run 1.11 or 1.12.

**Overall: Not passed.** Every check exited 0. 1.12.1 and 1.12.5 are blocked on an approved curated template. 1.12.6 render is not proven on a mid-range laptop. 1.12.7 has its capacity inputs blank. Phase 2 has not been started.

| Item | Plan (abridged) | Status | Evidence or blocker |
| --- | --- | --- | --- |
| 1.12.1 | Sign up, enroll in a curated roadmap, finish a daily session; Playwright end to end | Blocked | No approved template, so the curated test skips: `frontend/e2e/builder.e2e.ts:320` "a curated roadmap is started and a daily session finished" is listed as skipped (`1 skipped`). The sign-up test (`builder.e2e.ts:197`) passed, but it uses a manual roadmap. Needs your approval of a template |
| 1.12.2 | Build, validate and play a manual roadmap with zero model calls | Provable locally | `builder.e2e.ts` passed: "an invalid manual graph is refused, fixed, saved and played", "a roadmap is built, saved, reloaded and edited", and the other build tests. No AI client in any manifest or source. `backend/app/src/main/java/com/questengine/planning/package-info.java` says model calls start in Phase 2. CI has not run it |
| 1.12.3 | Two prerequisites completed at the same moment unlock the next node exactly once, against real PostgreSQL | Evidenced locally | `NodeCompletionIT` 17 passed in this run. Lock experiment by the builder (not rerun here): removing only the user lock, all 17 pass; removing the user and enrollment locks, 6 fail. So the enrollment lock carries what the test checks. Repeated runs were not done in this gate |
| 1.12.4 | Repeating a completion request changes nothing and returns 200 | Evidenced locally | `NodeCompletionIT` 17 passed; its cases include repeat completion (1.8.2 evidence). Same lock experiment as 1.12.3 |
| 1.12.5 | Release acceptance test 1 passes | Not passed | Blocked on an approved template. Mechanism rehearsed: `TwoLearnersIT` 2 passed in this run, on a made-up template, which does not count as release test 1 |
| 1.12.6 | 200-node graph renders under 1 s on a mid-range laptop; API p95 under 300 ms; daily-view median under 500 ms | Met locally; render unproven on a mid-range laptop | Timings below. This machine is faster than a mid-range laptop, and the 4x CPU throttle is a proxy |
| 1.12.7 | Estimate Phases 2 to 4 against measured team capacity | Scope and method only; capacity blank | `docs/design/phase-estimate.md`: task counts Phase 2 72, Phase 3 55, Phase 4 57; external blockers; the formula. Blank inputs: `m`, `h_i`, `f`, `e_p`, `r`, `w_p`. Phase 1 commit times measure no team |

Timings from this run (this machine, one request or one draw at a time):

| Measure | Result | Target |
| --- | --- | --- |
| `GET /api/me/daily`, 5 enrollments of 200 nodes (`check-enrollments.sh`) | median 36 ms, p95 45 ms, slowest 56 ms | p95 under 300 ms |
| `GET /api/enrollments/{id}/daily` | median 36 ms, p95 40 ms, slowest 49 ms | p95 under 300 ms |
| Daily view shown in the browser (`builder.e2e.ts:474`) | median 64 ms | median under 500 ms |
| 200 steps, 297 links, drawn (browser) | median 153 ms | under 1 s |
| 200 steps, 1000 links, drawn (browser) | median 313 ms | under 1 s |
| 200 steps, 297 links, CPU 4x slower (proxy) | median 301 ms | under 1 s |
| 200 steps, 1000 links, CPU 4x slower (proxy) | median 540 ms | under 1 s |

Commits: 31 commits, since pushed (in `529facf..5a24076`), `dfa1b24` to `a07a2fa`. The 1.12 commits are: package prompt `0971170`, plan `32a734c`, 1.12.3 and 1.12.4 `1ae025b`, 1.12.5 `bba9294`, 1.12.1 and 1.12.2 `afc1c92`, 1.12.6 `9f30cfa`, 1.12.7 `a07a2fa`.

### Checks run for package 1.12 (2026-12-27, HEAD `a07a2fa`)

| Check | Result | Exit |
| --- | --- | --- |
| Backend `.\mvnw.cmd verify` from `backend/` (JDK 21, `JAVA_HOME` set to `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot`) | graph-core unit: `Tests run: 87, Failures: 0, Errors: 0, Skipped: 0`. App unit: `Tests run: 370, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 580, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous release). `BUILD SUCCESS`, `Total time: 02:14 min`. 0 Docker messages, so no rerun | 0 |
| Frontend `npm test` | `Test Files 29 passed (29)`, `Tests 236 passed (236)` | 0 |
| Frontend `npm run build` | `✓ built in 212ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven binary `~/.m2/wrapper/dists/apache-maven-3.9.16/0daed3be.../bin/mvn` | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` (stderr not redirected) | `Container questengine-backend-1 Healthy`; `Container questengine-frontend-1 Healthy`; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-builder.sh` | `14 passed (21.6s)`, `1 skipped` (the curated test, "no approved template") | 0 |
| `scripts/ci/check-catalog.sh` | `CATALOG CHECK PASSED: 0 approved versions loaded, 0 entries listed.` | 0 |
| `scripts/ci/check-enrollments.sh` | `ENROLLMENT CHECK PASSED: enroll, read, list, reschedule, progress, the daily queue, abandon and the timings work through http://127.0.0.1:8080.` | 0 |
| `scripts/ci/check-roadmaps.sh` | `ROADMAP CHECK PASSED: the proxy refused over-limit requests and the roadmap was deleted.` | 0 |
| `scripts/ci/check-auth.sh` (after the other four) | `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` (after check-auth) | `restore_test.marker\|1000\|...`; `RESTORE TEST PASSED: every table matches, in 3 seconds.` | 0 |

Totals: 87 graph-core and 370 app unit tests passed; 580 integration tests run, 579 passed, 1 skipped (`MigrationIT`, previous release); 236 frontend tests passed in 29 files; 14 browser tests passed and 1 skipped. Nothing failed. No Docker failure occurred, so no backend rerun was needed.

Review: no reviewer check of the 1.12 commits is recorded in this file.

Open:
- Done: pushed, and CI passed on `5a24076`.
- An approved curated template for 1.12.1 and 1.12.5 (user; Product 1.5.1 to 1.5.4).
- A mid-range laptop for the 1.12.6 render (user).
- Team capacity inputs for 1.12.7 (user).
- Staging: no host and no deploy.
- Decision 0031 was settled after this run (2026-12-28): see implementation plan 2.2.
- The 1.12.3 lock experiment was the builder's and was not rerun in this gate.

## 2.1 Job infrastructure

Built 2026-12-28 and 29 from `prompts/2.1-plan.md`. Full `verify` at `ec781c0`: graph-core 87, unit 391, integration 652,
0 failures, 1 skipped (`MigrationIT`, no previous release). Frontend at `df4da28` (unchanged since): 236 passed,
typecheck and build clean. `scripts/ci/check-jobs.sh` passed through nginx before `e95647c` and `ec781c0`. `reviewer`
found no serious defect, in the build or in the fixes; its minor findings are fixed. `e95647c` and `ec781c0` were not
reviewed again. Nothing is pushed.

| Task | Status | Commits | Evidence |
| --- | --- | --- | --- |
| 2.1.1 Job table and settings | Done locally | `f5f8cdf` | `GenerationJobSchemaIT` 6, `QuestEnginePropertiesTest` 15 |
| 2.1.2 Claim and lease | Done locally | `d882b3b`, `983b7ce` | `JobClaimIT` 13, `JobWorkerIT` 10 |
| 2.1.3 Recovery, attempts, finish | Done locally | `52a7faf`, `5a9f720`, `c4291cc`, `79581a5`, `b5d04d5`, `e95647c`, `ec781c0` | `JobSweeperIT` 9, `JobRecoveryIT` 11, `DatabaseFailuresTest` 18 |
| 2.1.4 Client request key | Done locally | `93bacda`, `9c4188a` | `JobSubmitIT` 10 |
| 2.1.5 Status and events | Done locally | `f1eb546`, `f88079f`, `2ade36c` | `JobApiIT` 3, `JobStreamIT` 8 |
| 2.1.6 Job ID in logs | Done locally | `40da36c` | `JobLogIT` 2 |

No handler exists until 2.4, so no job runs in the app. Open: no database socket timeout; `save-timeout` is not checked
against the lease at startup (record 0045). Test containers were limited in `db451a0` (one test process, 4 cached
contexts).

## 2.2 Goal matching and shared cache

Built 2026-12-29 from `prompts/2.2-plan.md`, on `feature/2.2-goal-matching-cache`. Full `verify` at `4ea4878`: graph-core
87, unit 895, integration 838, 0 failures, 1 skipped (`MigrationIT`). Frontend at `04cf8a8` (unchanged since): 241
passed, typecheck and build clean. At `1084272` the six CI stack scripts and `restore-test.sh` exited 0 and the browser
run had 14 passed, 1 skipped; they were not rerun after the review fixes, and CI has not run on this branch.
`reviewer` found no live defect; its findings were fixed in `0681447`, `3bbac9d` and `4ea4878`, which were not reviewed
again. The one about 2.4 is in record 0046.

| Task | Status | Commits | Open |
| --- | --- | --- | --- |
| 2.2.1 Goal matching | Done locally | `8b6f4e3` | |
| 2.2.2 Cache key | Done locally | `1c9b7bc` | |
| 2.2.3 Store only checked plans | Done locally | `a9de993` | No caller until 2.4 and 2.5 |
| 2.2.4 Nothing personal | Done locally | `a9ac178` | |
| 2.2.5 Private copy | Done locally | `afe64f2`, `982cb90` | No caller until 2.6 |
| 2.2.6 Opt-in | Done locally | `a9de993` | |
| 2.2.7 Expiry and off switch | Done locally | `1c9b7bc`, `d65606e` | |
| 2.2.8 Policy acceptance | **Open** | `04cf8a8`, `0681447` | A person must write and approve the policy text |
| 2.2.9 Opt-out and removal | Partly | `2494093`, `334a9a3` | Account deletion waits for 4.7.4 |
| 2.2.10 Screening | Done locally, imperfect | `a9ac178`, `4ea4878` | Word lists miss some health topics and all names |
| 2.2.11 Report and withdraw | Done locally | `d65606e`, `334a9a3` | No operator alert |
| 2.2.12 Event log | Done locally | `1c9b7bc`, `1084272`, `3bbac9d` | |

Release acceptance test 2 stays open until 2.6. Before sharing is switched on: the policy text, 2.5's health
classification and the 2.11.6 screens. Once a policy is approved, CI scripts and browser tests must accept it.

## 2.3 Allowance accounting

Built 2026-12-29 from `prompts/2.3-plan.md`, on `feature/2.3-allowance-accounting`. At `e5fecd2`, `mvnw verify`:
graph-core 87, unit 909, integration 893, 0 failures, 1 skipped (`MigrationIT` upgrade check, no release yet);
`check-jobs.sh` passed against a freshly built stack. No frontend change. The other stack scripts and the browser tests
were not run, and CI has not run on this branch. The local `questengine` database has no jobs and is not yet migrated.
`reviewer` found nothing critical or high; its findings were fixed in `61c064e`, `cfa16c0` and `e5fecd2`, which were not
reviewed again. See record 0047.

| Task | Status | Commits | Open |
| --- | --- | --- | --- |
| 2.3.1 Reserve | Done locally | `5326258` | |
| 2.3.2 Settle | Done locally | `cd57bff`, `cfa16c0` | No cancel button (plan question 5) |
| 2.3.3 Usage rows | Done locally | `bf63de8`, `e5fecd2` | No model call until 2.4 reports tokens |
| 2.3.4 Caps and spend limit | Done locally | `864ba46` | 2.4 must enforce the caps per call |
| 2.3.5 Rate limit | **Open** | `d214ed6`, `61c064e` | No caller until 2.6 |
| 2.3.6 Settings | Done locally | `4861b25` | Model, prices, caps and amounts are placeholders |

## 2.4 Generation worker

Built 2026-12-29 from `prompts/2.4-plan.md`, on `feature/2.4-generation`. At `5d71fab`, `mvnw verify`: graph-core 87,
unit 1130, integration 931, 0 failures, 1 skipped (`MigrationIT` upgrade check, no release yet); `check-jobs.sh` passed
against a freshly built stack with no warnings at startup. No frontend change. The other stack scripts and browser tests
were not run, and CI has not run on this branch. `reviewer` found one serious and one medium problem; the serious one
(`f01bb54`) and a low one (`912f7a9`) were fixed, with a slow screening pattern from 2.2 (`5d71fab`), and those fixes
were reviewed. The medium one is the open question. See record 0048.

| Task | Status | Commits | Open |
| --- | --- | --- | --- |
| 2.4.1 Provider and models | Done locally, unproven | `e44a84c`, `042d205` | No real provider call |
| 2.4.2 Prompt | Done locally | `2a3f8c5` | |
| 2.4.3 Draft checks | Done locally | `aa752a7`, `0cece91`, `f01bb54` | Safety review is 2.5 |
| 2.4.4 Retries and time limits | Done locally | `c57c889`, `912f7a9` | No pause before retrying a busy provider |
| 2.4.5 Server keys and XP, save | Done locally | `f500041` | Off until 2.5 |
| 2.4.6 Plausibility | Done locally | `aa752a7` | Sizes are placeholders |
| 2.4.7 Link list | Done locally | `814a77f` | |
| 2.4.8 Contract tests | **Open** | `0cece91` | Answers are hand-written, not recorded |

## 2.4b Users' own provider keys

Built 2026-12-29 on `feature/2.4b-own-keys`. At `a4be8ea`, `mvnw verify`: graph-core 87, unit 1193, integration 1012,
0 failures, 1 skipped (`MigrationIT` upgrade check, no release yet). On a freshly built stack every CI stack script and
the restore test passed, with no warnings in the backend log. The frontend did not change, and CI has not run on this
branch. The first independent run found `check-jobs.sh` broken by `V17`, fixed in `9670897`. `reviewer` found no path
from one user's key to another and no key leak; its two medium findings (prompts logged at DEBUG, a removed key coming
back) and three low ones were fixed and checked. See record 0049.

| Task | Status | Commits | Open |
| --- | --- | --- | --- |
| 2.4b.1 Encrypted storage | Done locally | `c836dd3`, `25a7055` | |
| 2.4b.2 Add, check, remove | Done locally, unproven | `ccfa6d1`, `aa0d4d8` | No real provider check |
| 2.4b.3 Owner's key at the call | Done locally | `a6bd7a4`, `82e4862` | No request endpoint until 2.6 |
| 2.4b.4 Accounting and limits | Done locally | `bce7162` | Limits are placeholders |
| 2.4b.5 Isolation and leaks | Done locally | `52d4e66`, `747553b` | |
| 2.4.4 Rejected calls (user, 2026-12-29) | Done locally | `699a88b`, `b23ddef` | Anthropic may report no credit as a 400 |

Off until a provider is listed in `own-keys.providers` after its terms are checked, and `USER_KEYS_SECRET_V1` is set.
`bash ./mvnw` fails on this machine at the Maven download's checksum; `mvnw.cmd` passes with the same expected value.

## Plan change: islands and sakura trees

Approved by the user on 2026-12-29, on `docs/living-islands`. Documents only. Designed by `planner` and checked against
the plan; no code or tests changed.

**Why this design.** The land is one fixed sequence of cells for each seed, so a bigger island contains the smaller one
and "growing only adds" cannot be broken. Integers only, so every machine agrees. Deadlines are decided from dates, so a
late or repeated job cannot change a result. A skill and its island are one row, being one to one. The packages sit
after 2.9 because tree death needs day rollover and Rest Mode; the plain Java island core (2.9b) depends on nothing and
could be built earlier.

**Confirmed by the user on 2026-12-29** ("use your answers", growth in estimated minutes included): growth counts completed tasks, not checklist ticks; a
replacement sapling has the size already earned; planting clears nearby grass, bushes and stones; a run at 500 trees must
use another skill; an island grows one step (60 cells) per 2 completed hours; a run that placement fully credits keeps a
sapling with no deadline; skills cannot be renamed or runs moved; only a new target date, not removing it, gives a new
sapling.
Also confirmed: the island packages stay after 2.9.

## 2.5 Safety review

Built 2026-12-29 from `prompts/2.5-plan.md` with a fake model only. Generation stays off: no policy or approval ships.
At `708e177`, `mvnw verify`: graph-core 87, unit 1413, integration 1076, 0 failures, 1 skipped (`MigrationIT`), and on
a fresh stack the CI scripts and restore test passed (one builder test skipped). An independent run at `73419d1` passed
too. `reviewer` found one serious, two medium and two low problems, all fixed, then three small ones, fixed in
`c7ca462` and `725e940`. Their review found that money and object weights were refused as health (`d2f7423`,
`c4bb3fe`). At `c4bb3fe`, `mvnw verify`: graph-core 87, unit 1484, integration 1082, 0 failures, 1 skipped; the last
review passed it. The enrollment check's speed limit was missed once while Maven ran alongside (315 ms of 300) and was
59 ms alone. CI has not run on this branch.

| Task | Status | Commits | Open |
| --- | --- | --- | --- |
| 2.5.1 Versioned policy | Loader done | `0787d06`, `708e177` | A person writes the policy |
| 2.5.2 Classify before and after | Done locally, unproven | `f0ffac4`, `4bf5143`, `c0e6627`, `ff18b32`, `4fb7a61`, `c7ca462`, `725e940`, `d2f7423`, `c4bb3fe` | No real model |
| 2.5.3 Health plans | Done locally | `2f3daf9`, `5c89bef` | Needs approved bounds |
| 2.5.4 Block and explain | Done locally | `8e90fd9`, `73419d1` | 2.6 repeats the leak test on previews |
| 2.5.5 Reviewer approval | **Open** | `0787d06` | A qualified reviewer |

## 2.6 Preview and acceptance

Built 2026-12-30 from `prompts/2.6-plan.md` with fake models only. Not pushed. Design:
[0052](design/decisions/0052-preview-and-acceptance.md).

At `22401a9`, one uninterrupted `mvnw verify`: graph-core 87, unit 1495, integration 1217, 0 failures, 1 skipped
(`MigrationIT`, previous release). (The builder's first full run was stopped when the machine ran low on memory.) On a
fresh stack (`qe-check26`), `check-jobs.sh`, `check-roadmaps.sh` and `check-enrollments.sh` passed; `check-auth.sh`,
`check-catalog.sh`, `check-builder.sh` and the restore test were not run. `reviewer` found nothing above low; both
findings are recorded (record 0052 limits, and the repeat count of catalog matches).

| Task | Status | Commits | Main evidence |
| --- | --- | --- | --- |
| 2.6.1 Ask for a plan | Done locally | `c9273d8`, `c1d64ae` | `GenerateIT`, `GenerateOffIT`, `PreviewLeakIT` |
| 2.6.2 Hidden preview | Done locally | `2aa095a`, `f653c3a`, `c1d64ae` | `HiddenPreviewIT`, `PreviewIT`, `GenerationJobSchemaIT` |
| 2.6.3 Accept once | Done locally | `2a3a12f` | `PreviewAcceptIT` |
| 2.6.4 Reject, expire, clean up | Done locally | `2534550` | `PreviewEndIT` |
| 2.6.5 Measures | Done locally | `4b8fd1e` | `PlanMetricsIT` |

Open: the preview lifetime (7 days) and wishes limit (500) are placeholders.
