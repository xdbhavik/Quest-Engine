# Progress

A task is done only with evidence. "Open" lists what is still needed, and from whom.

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

Checked on 2026-12-24 at commit `1b6596a` (clean tree), on Windows with local Docker. Nothing has been pushed or deployed.
**Overall: Partly done.** All seven tasks are done locally. CI and staging have not run, because the remote and staging do not exist yet.

| Task | Status | Commits | Evidence from this run |
| --- | --- | --- | --- |
| 1.2.1 Users table | Done | `6155995` | `UserSchemaIT` 15 passed |
| 1.2.2 Register, login, logout | Done | `2f3a109`, `135a12b`, `e2ce60e` | `AuthIT` 30 passed; `LogRedactionIT` 1 passed; `BcryptLimitTest` 1 passed; `check-auth.sh` passed |
| 1.2.3 Session required for the API, CSRF, cookie | Done | `f37883f`, `96a836b`, `1b6596a` | `SecurityIT` 15 passed; `SecureCookieIT` 1 passed; `check-auth.sh` checked HttpOnly and SameSite=Lax on the cookie |
| 1.2.4 Sessions in PostgreSQL | Done | `7ae44a3` (tests also `2f3a109`) | `SessionStoreIT` 2 passed; `restore-test.sh` passed with `spring_session` tables present |
| 1.2.5 GET and PATCH /me | Done | `f33282b`, `579fc0e` | `MeIT` 32 passed |
| 1.2.6 Rate limits on auth endpoints | Done | `f980a4e`, `96a836b`, `4ab989a` | `RateLimiterTest` 9 passed; `RateLimitIT` 14 passed; `check-auth.sh` showed forged `X-Forwarded-For` headers still hit 429 |
| 1.2.7 Owner check and admin rule | Done | `555bd47` | `OwnerCheckIT` 3 passed |

Commits were checked with `git log`: all 14 hashes exist and their subjects match the task numbers above.

### Checks run for package 1.2 (2026-12-24, HEAD `1b6596a`)

| Check | Result | Exit |
| --- | --- | --- |
| Backend `mvnw.cmd -B -ntp verify` (JDK 21) | Unit: `Tests run: 39, Failures: 0, Errors: 0, Skipped: 0`. Integration: `Tests run: 128, Failures: 0, Errors: 0, Skipped: 1` (`MigrationIT`, previous-release check). `BUILD SUCCESS` | 0 |
| Frontend `npm test` | `Test Files 1 passed (1)`, `Tests 4 passed (4)` | 0 |
| Frontend `npm run build` (`tsc --noEmit` and `vite build`) | `built in 129ms` | 0 |
| `scripts/ci/check-graph-core-ban.sh` with the Maven wrapper binary | `ok: graph-core passes as it is`; `ok: org.springframework:spring-context:6.2.0 is rejected`; `ok: jakarta.persistence:jakarta.persistence-api:3.1.0 is rejected` | 0 |
| `scripts/start.ps1` | Images built; all three containers Healthy; `Quest Engine is running at http://127.0.0.1:8080` | 0 |
| `scripts/ci/check-auth.sh` (after start) | `Register, login, /me and logout work through http://127.0.0.1:8080.`; `AUTH CHECK PASSED: forged X-Forwarded-For headers still reached the limit.` | 0 |
| `scripts/db/restore-test.sh` (after auth check) | 5 tables and `restore_test.marker` 1000 rows; `RESTORE TEST PASSED: every table matches, in 4 seconds.` | 0 |

Totals: 39 unit tests and 128 integration tests passed, 1 skipped (previous release); 4 frontend tests passed. Nothing failed and nothing was left unrun.

Review: the reviewer found no serious defect reachable through the 1.2 endpoints. Four findings were fixed: a limiter deadlock, a PATCH lock test, scalar coercion, and a cookie override test.

### Open decisions for you

These are not blockers for the code, but they need your decision:

a. **Login lockout by email.** The per-user bucket is keyed by email only. Anyone can lock a known email out of login for as long as they keep sending 5 requests a minute.
b. **Logout shares the per-IP limit.** On a shared address, a logout can get 429 and leave the session alive.
c. **No absolute session lifetime on the server.** The 30 days is only the cookie max-age. A stolen cookie that is still used lasts indefinitely.

Defaults in use, to confirm or change:

1. Sessions last 7 days idle, with a 30-day cookie max-age.
2. Sign-in limits are 10 a minute per IP and 5 a minute per user (the planner suggested 30 per IP).
3. Registration reveals that an email is taken, until email verification in Phase 3.
4. Reserved usernames such as `admin` wait for task 4.4.4.

### Still open for 1.2

- CI: needs the remote, a push you approve, and a first run.
- Staging: needs a host and a deploy.

