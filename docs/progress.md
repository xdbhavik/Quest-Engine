# Progress

A task is done only with evidence. "Open" lists what is still needed, and from whom.

**CI, checked 2026-12-24.** `main` was pushed to GitHub up to `b02f952` (1.1). The one CI run there: `frontend` and `stack`
passed; `backend` failed at "Prove graph-core rejects Spring and JPA" (exit 1), so its tests did not run. The cause is not
yet known. Later commits are local only. Statements below that nothing is pushed or that CI has not run predate this check.

**Handoff, 2026-12-24.** 1.1 to 1.3 are built and checked locally (1.3 recorded at `6b0ac95`). Current step: 1.4 planning,
from `prompts/1.4.md`; no 1.4 code until the user approves the plan. Process per package: prompt, `planner`, approval,
`builder`, `reviewer`, `runner`, update this file and `design/`, report, wait. Push, deploy and new dependencies need the
user's yes; `project-plan.pdf` and `implementation-plan.md` are never edited. Open from the user: the log of the failed
GitHub CI step on `b02f952`.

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
