# Design documentation

How Quest Engine is built and why. The two sources of truth are [the project plan](../project-plan.pdf) and
[the implementation plan](../implementation-plan.md), with the approved [addendum](../project-plan-addendum.md); these documents describe the code and never override them. Where
the code differs from a source, the record says so and cites the section.

- [Architecture](architecture.md): the system overview.
- [Phase estimate](phase-estimate.md): task counts, dependencies, blockers and risks for Phases 2 to 4.
- Runbooks: [deploy](../runbooks/deploy.md), [backup and restore](../runbooks/backup-restore.md),
  [catalog](../runbooks/catalog.md), [XP mismatch](../runbooks/xp-reconciliation.md),
  [users' own keys](../runbooks/own-keys.md), [shared plans](../runbooks/plan-cache.md),
  [plan previews](../runbooks/plan-previews.md).
- [Progress](../progress.md): what is done, with evidence.

Update these after every package: add a record for each new decision and keep the architecture matching the code. Do not
rewrite an old record when a decision changes; add a new one and note that it replaces the old.

## Decisions

| Record | Title |
| --- | --- |
| [0001](decisions/0001-module-layout.md) | Plain Java graph core beside the Spring app |
| [0002](decisions/0002-spring-boot-3-5.md) | Spring Boot 3.5 on Java 21 |
| [0003](decisions/0003-error-envelope.md) | One error envelope for every API failure |
| [0004](decisions/0004-observability.md) | JSON logs, request IDs and metrics on a private port |
| [0005](decisions/0005-configuration.md) | Validated configuration with placeholder values |
| [0006](decisions/0006-migrations-and-tests.md) | Flyway migrations, tested on real PostgreSQL |
| [0007](decisions/0007-containers-and-proxy.md) | Containers, with nginx serving the app and proxying the API |
| [0008](decisions/0008-backup-restore.md) | Restore beside the target, then swap |
| [0009](decisions/0009-password-hashing.md) | bcrypt through a delegating encoder |
| [0010](decisions/0010-sessions-in-postgresql.md) | Server sessions in PostgreSQL with Spring Session |
| [0011](decisions/0011-cookie-and-csrf.md) | Session cookie with CSRF protection |
| [0012](decisions/0012-session-lifetime.md) | Sessions end after 7 idle days or 30 days in total |
| [0013](decisions/0013-client-ip.md) | The proxy, not the client, states the client address |
| [0014](decisions/0014-rate-limiting.md) | Fixed-window rate limits counted in PostgreSQL |
| [0015](decisions/0015-sign-in-limit-keys.md) | Sign-in limits per address, per email and address, and per email |
| [0016](decisions/0016-logout-limit.md) | Logout has its own rate limit buckets |
| [0017](decisions/0017-account-enumeration.md) | Sign-in reveals nothing; registration names a taken email |
| [0018](decisions/0018-owner-check.md) | One owner check, with no admin bypass |
| [0019](decisions/0019-account-data.md) | Account identifiers and stored fields |
| [0020](decisions/0020-strict-input.md) | Strict JSON input |
| [0021](decisions/0021-graph-model.md) | The graph core takes plain records and returns all failures |
| [0022](decisions/0022-graph-validation.md) | Cycle reporting and goal hygiene |
| [0023](decisions/0023-critical-path.md) | Critical path in minutes, with weights per enrollment |
| [0024](decisions/0024-property-tests.md) | Property tests with our own seeded generator |
| [0025](decisions/0025-over-limit-failures.md) | An over-limit graph reports only the limit failures |
| [0026](decisions/0026-draft-save.md) | A draft save makes a new immutable version |
| [0027](decisions/0027-roadmap-access-and-delete.md) | Roadmaps are owner-only, and deletion hides them |
| [0028](decisions/0028-plain-text-and-urls.md) | Text is stored as cleaned plain text, and URLs must be web URLs |
| [0029](decisions/0029-request-bounds.md) | Requests are bounded before they are parsed |
| [0030](decisions/0030-hostile-input.md) | Invalid input must be cheap to refuse |
| [0031](decisions/0031-shared-generation-cache.md) | Generated roadmaps are cached and shared between users |
| [0032](decisions/0032-curated-templates.md) | Curated roadmaps are approved template files loaded at startup |
| [0033](decisions/0033-system-account-and-curated-reads.md) | A system account owns curated roadmaps, which signed-in users may read |
| [0034](decisions/0034-manual-builder.md) | The builder edits a whole draft in the browser, with forms as the main route |
| [0035](decisions/0035-saving-from-the-editor.md) | A save that fails keeps the draft |
| [0036](decisions/0036-browser-tests.md) | Browser tests run against the whole stack |
| [0037](decisions/0037-enrollment-and-progress.md) | An enrollment pins a version, and progress is kept by stable keys |
| [0038](decisions/0038-placement-credit.md) | Placement credit is self-confirmed, limited and worth nothing |
| [0039](decisions/0039-pacing-and-resources.md) | Pace and resources are worked out on read, and nothing is dropped |
| [0040](decisions/0040-progress-engine.md) | Progress changes under two locks, and each effect happens once |
| [0041](decisions/0041-xp-ledger.md) | XP is an append-only ledger, and the total is a cached sum |
| [0042](decisions/0042-daily-queue.md) | The daily queue is worked out on read, within one budget |
| [0043](decisions/0043-app-shell-and-quest-screens.md) | A small router, one query cache, and a graph that is placed in a worker |
| [0044](decisions/0044-calls-name-their-account.md) | Every call names the account it is made for |
| [0045](decisions/0045-generation-jobs.md) | Planning work runs as jobs held in PostgreSQL |
| [0046](decisions/0046-plan-cache-and-policy.md) | How the shared cache is built |
| [0047](decisions/0047-allowance-and-spend.md) | A monthly allowance, a row for every attempt and a daily spend limit |
| [0048](decisions/0048-generation-worker.md) | One model call for each attempt, then checks, then a save |
| [0049](decisions/0049-own-provider-keys.md) | Users' own provider keys, and rejected calls cost nothing |
| [0050](decisions/0050-living-islands.md) | Islands that only grow, and a tree for each run (planned) |
| [0051](decisions/0051-safety-review.md) | Word rules and a model check before and after generation |
| [0052](decisions/0052-preview-and-acceptance.md) | A preview is a hidden roadmap, and accepting it starts one run |
