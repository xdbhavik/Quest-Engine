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

## 1.2 Accounts and sessions

**Handoff, 2026-12-24.** Stopped at the user's request after commit step 1 of 8. Nothing has been pushed or deployed.
The plan is approved and saved in `prompts/1.2-plan.md`; `prompts/1.2.md` still applies.

| Task | Status | Commit and evidence |
| --- | --- | --- |
| 1.2.1 Users table | Built, not yet reviewed | `6155995`. `mvnw verify` passed: 29 unit tests; 28 integration tests, 1 skipped (previous release); includes `UserSchemaIT`, 15 passed |
| 1.2.2 to 1.2.7 | Not started | None |

- **Half done:** nothing.
- **Uncommitted files:** none after the commit that adds this handoff.
- **Not run for this step:** frontend tests, CI scripts, the restore test and `scripts/start`. The local stack still has
  the 1.1 images.
- **Still to do at the end of 1.2:** reviewer pass, runner's full run, task table.

### Next step

Commit step 2, "1.2.4 session tables and Spring Session":

1. Add `org.springframework.session:spring-session-jdbc` (approved) to `backend/app/pom.xml`.
2. Add `V3__sessions.sql`, an exact copy of Spring Session's `schema-postgresql.sql`.
3. In `application.yml`, set `spring.session.jdbc.initialize-schema: never`, session timeout 7 days, and the cookie to
   30 days max age, HttpOnly, SameSite=Lax and Secure.
4. Add tests, run `mvnw verify`, commit.

### Notes for later steps (not yet tried)

- `ObservabilityIT` calls `/api/fail-in-filter`, so the test-only security chain must open it as well as `/api/test/**`.
- `totalXp` is left out of `GET /me`: neither the prompt nor the project plan asks for it there.

### Questions for you

None block the next step. These defaults are in use because you approved the plan without answering them separately.
Say if any should change:

1. Sessions last 7 days idle, with a 30-day cookie.
2. Sign-in limits stay at 10 a minute per IP and 5 per user (the planner suggested 30 per IP).
3. Registration may reveal that an email is taken, until email verification in Phase 3.
4. Reserved usernames such as `admin` wait for task 4.4.4.

From 1.1: the default daily budget (60 minutes) and the other rate limits are still placeholders to confirm.
