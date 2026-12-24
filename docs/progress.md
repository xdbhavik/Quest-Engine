# Progress

A task is done only with evidence. "Open" lists what is still needed, and from whom.

**CI, checked 2026-12-24.** `main` was pushed to GitHub up to `b02f952` (1.1). The one CI run there: `frontend` and `stack`
passed; `backend` failed at "Prove graph-core rejects Spring and JPA" (exit 1), so its tests did not run. The cause is not
yet known. Later commits are local only. Statements below that nothing is pushed or that CI has not run predate this check.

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

