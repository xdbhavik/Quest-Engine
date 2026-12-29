# Quest Engine: phase-wise implementation plan

Dec 24, 2026 · @Tissue

Quest Engine ships in four phases, and each phase closes only when its exit gate passes. The Quest Engine Final Project Plan is the source of truth: this plan says how and in what order to build it, and changes nothing in it.

## Phase roadmap

*Diagram: Each phase opens only after the previous exit gate passes (Phase roadmap · 4 phases, 4 exit gates)*

+ Phase 1: Play a curated or manual roadmap · Accounts, graph core, templates, manual builder · Placement, enrollment, daily queue, XP ledger · Skill tree and accessible list view
+ Gate 1 · A user finishes a daily session · Concurrent completions unlock the · next node exactly once
+ Phase 2: Custom planning and progress · Generation jobs, shared cache, allowance, safety review · Streaks, freezes, Rest Mode · Achievements and in-app notifications · Islands and trees
+ Gate 2 · Unsafe drafts stay inaccessible · Failed jobs release their quota · Midnight replay preserves balances
+ Phase 3: Changes and retention · Re-planning, template migration, 14-day rollback · Daily reminders and streak-at-risk nudges · Web Push and email digest
+ Gate 3 · Stale previews are rejected safely · Earned progress survives rollback · Reminders respect consent and time
+ Phase 4: Public release · Sharing, discovery, forks, public profiles · Moderation, exports, badges, themes · Privacy, hardening, pricing and launch decisions
+ Gate 4: backend ready · Permission, deletion · and restore tests pass · Launch decisions are recorded
+ Phase 1: Play a curated or manual roadmap → Gate 1
+ Phase 2: Custom planning and progress → Gate 2
+ Phase 3: Changes and retention → Gate 3
+ Phase 4: Public release → Gate 4: backend ready
+ Gate 1 → Phase 2: Custom planning and progress
+ Gate 2 → Phase 3: Changes and retention
+ Gate 3 → Phase 4: Public release
+ Gate 4 → Final frontend (blocked: waiting for assets and design)
+ Final frontend → Final frontend gate: public launch

The gates are the exit criteria in §14. Template writing in Phase 1 and pricing measurement from Phase 2 onward run alongside engineering.

## How to use this plan

Work top to bottom: finish a phase’s work packages in order, pass its exit gate, then open the next phase.

- **References.** `§` points to a section of the project plan. `C` numbers point to the table of decisions below.
- **Task IDs.** `1.8.3` means Phase 1, package 8, task 3. Use the ID in tickets, branches and pull requests.
- **Conflicts.** If this plan and the project plan disagree, the project plan wins and this plan gets corrected.
- **Addendum.** [project-plan-addendum.md](project-plan-addendum.md) wins over the project plan for islands and trees, and for when the final frontend is built.
- **Dates.** None are given. The project plan says to estimate each phase against team capacity after the Phase 1 slice (§14).

A task is done when:

1. The code is reviewed and merged, with its Flyway migration if the schema changed.
2. Its automated tests pass in CI, including the failure cases the task names.
3. Every endpoint it touches checks the owner’s scope and returns the standard error envelope.
4. It runs on staging, with logs carrying request and job IDs.

The v1 non-goals stay out of every phase: real-time collaboration on one roadmap, native mobile apps, a paid roadmap marketplace, and medical, legal or financial advice (§1).

## Decisions where the project plan is open

The project plan is silent or inconsistent on 25 points. Each is settled below, and every phase follows these decisions. They fill gaps only and do not edit the project plan.

| ID | Gap or conflict | Decision | Needed for |
| --- | --- | --- | --- |
| C1 | The stack is Spring Boot 3.x (§3), but 3.5 was the last 3.x line and its [open-source support ended in June 2026](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) | Build on Spring Boot 3.5 with Spring AI 1.x, as the project plan states. Before public launch, buy 3.5 support or upgrade to a supported release (4.8.7) | Phase 1 |
| C2 | The daily budget is per enrollment (§5.2 table) and per user (§5.2 note, §6.3) | The user-level budget caps the daily queue. The enrollment value only paces that enrollment | Phase 1 |
| C3 | Placement has no assessment method and no endpoint (§4.1, §11) | The learner declares a starting level and confirms which prerequisites they know. Both go in the enroll request | Phase 1 |
| C4 | The lifecycle diagram points a reopened node to LOCKED (§6.2). The text covers only downstream nodes (§6.4) | A reopened node becomes AVAILABLE if its prerequisites hold, otherwise LOCKED | Phase 1 |
| C5 | Abandoning a started node and the ABANDONED status exist, but neither has an endpoint (§6.2, §5.2) | Add one endpoint for each, listed under API by phase | Phase 1 |
| C6 | It is not stated whether a node can complete straight from AVAILABLE or with open checklist items | Completion requires IN\_PROGRESS. Open items raise a confirmation but do not block | Phase 1 |
| C7 | “Tier-boundary node” is not defined (§9.1) | The bonus is paid when the last required node in a tier completes, once per tier per enrollment | Phase 1 |
| C8 | One XP row per node (§9.1) does not say how milestone and roadmap bonuses are keyed | Unique on enrollment, reason and award key. Bonuses use a tier or roadmap key | Phase 1 |
| C9 | The curated catalog has no table or endpoint, and discovery filters by tag without a tag field (§4.1, §11) | Add `catalog_entries` and `GET /catalog` in Phase 1, and roadmap tags in Phase 4 | Phases 1, 4 |
| C10 | Saving a draft creates a new version (§11), and authors also publish versions (§4.3.1) | Every valid save becomes the latest version. The editor says so before saving a public roadmap | Phase 1 |
| C11 | `checklist_progress` points to an item ID, but progress must follow stable checklist keys (§5.2, §8) | Store `checklist_key` on both tables. The endpoint’s `itemId` carries that key | Phase 1 |
| C12 | Resources are chosen by the user’s constraints, but a resource stores only kind, URL and title (§4.1, §5.1) | Add cost, language and level to `node_resources` | Phase 1 |
| C13 | Deadline urgency has a 0–1 range but no formula (§6.3) | Remaining minutes divided by minutes available before the target date, capped at 1. No target date gives 0 | Phase 1 |
| C14 | Page 7 is cut off: “A single-enrollment pause preserves the global streak only when…” | …the user has no other active, unpaused enrollment on that date | Phase 2 |
| C15 | No model provider or list of supported models is named | Pick at least one before package 2.4 and keep it in configuration | Phase 2 |
| C16 | There is no endpoint to expand a node or to reject a generation preview (§4.4, §7) | Add both, listed under API by phase | Phase 2 |
| C17 | `ai_usage` lacks model, attempt, cost and outcome, which §7 requires | Add those columns, one row per attempt | Phase 2 |
| C18 | Not stated: freezes for XP earned before Phase 2, or earned while already holding two | Grant for past 500-XP steps up to the cap of two. A step reached at the cap is recorded but adds nothing | Phase 2 |
| C19 | Achievements have tables but no phase, criteria or endpoint. “Badges” in Phase 4 could mean these or the SVG badge | Award achievements in Phase 2. Build profile display and the SVG badge in Phase 4 | Phases 2, 4 |
| C20 | Timezone is stored on the user and on notification preferences (§5) | The user value drives streaks and activity dates. The preference value drives reminders and defaults to the user value | Phases 2, 3 |
| C21 | Rollback must show archived progress in a preview, but has a single endpoint (§8, §11) | Add a rollback preview endpoint. Rollback then takes its proposal ID | Phase 3 |
| C22 | One-click unsubscribe and category mutes have no endpoint or column (§9.3, §9.4) | Add an unsubscribe endpoint and `muted_types` on preferences | Phases 2, 3 |
| C23 | Phase 4 features lack endpoints or columns: share-token rotation, moderation, data export, account deletion, profile sections, badge token | Add them as listed under API and data model by phase | Phase 4 |
| C24 | Password reset and email verification are not mentioned | Treat reset as required before public launch and verification as required before the email channel | Phases 3, 4 |
| C25 | Users cannot bring their own provider key, and every new job reserves allowance (§4.1, §7) | Support our keys and the user's own. Own-key jobs use no allowance or spend limit of ours, and never fall back to our key | Phase 2 |
| C26 | Islands are not in the project plan | Each account starts with one small unnamed island. The first skill names it; each new skill adds one in the same ocean. A run picks or names a skill at its start. Catalog entries suggest one. No AI call | Phase 2 |
| C27 | How islands are made | `island-core`, plain Java, integers only. Same seed, generator version and size always give the same island. Old generator versions stay in the code | Phase 2 |
| C28 | How islands grow | Size follows the completed minutes of all the island's runs, and rises when trees need room. It never falls. Growing only adds. Limits are in configuration | Phase 2 |
| C29 | What the island API returns | Land cells, plus asset key, position, rotation and scale for each object. No 3D files | Phase 2 |
| C30 | Saplings and planting | Given when a run starts. One living or bloomed tree per run, planted once, on land and clear of other trees. A late tree appears at the size earned | Phase 2 |
| C31 | Tree growth | First completions of nodes, in estimated minutes. Placement credit never counts. Percentage and stage never go back | Phases 2, 3 |
| C32 | Blooming | When the run becomes COMPLETED with some work done. Permanent | Phase 2 |
| C33 | Tree death | When the target date ends in the user's timezone before COMPLETED, or on abandoning. No date, no deadline. Rest Mode freezes it. Unplanted saplings too. Decided by date, never by when a job runs | Phase 2 |
| C34 | After a tree dies | Work, XP, streaks, badges and island size stay. The dead tree stays. A new target date gives a new sapling | Phase 2 |
| C35 | Where growth and death happen | Inside the completion transaction. Lock order: user, roadmap, enrollment, island, tree. No layout is generated there. Deaths reuse the 2.8 rollover and shared clock | Phase 2 |
| C36 | Island access and data rights | Owner only. In export and account deletion. Every island has a list version | Phases 2, 4 |
| C37 | When the real frontend is built | Plain test screens until the models and design arrive, then package 4.12. Public launch waits for gate 4.13 | Phases 1 to 4 |

C26 to C37 record an approved addition ([addendum](project-plan-addendum.md)), not gaps in the project plan.

The risk table lists a Canvas fallback (§15), while §3 defers Canvas unless the 200-node limit changes. This plan follows §3: SVG plus list mode, with no Canvas work.

## Build conventions for every phase

These rules come from the project plan and apply to all code from the first commit.

### Backend modules

The module split is an implementation choice. The graph core’s independence is a project plan requirement (§3).

| Module | Owns | First phase |
| --- | --- | --- |
| `graph-core` | Validation, topological layers, critical path, unlock evaluation, ranking. Plain Java, no Spring or JPA | 1 |
| `island-core` | Island land, objects, room for trees, tree growth and deadline rules. Plain Java, no Spring or JPA | 2 |
| `identity` | Users, sessions, CSRF, roles, `/me` | 1 |
| `blueprint` | Roadmaps, versions, nodes, edges, checklists, resources, catalog | 1 |
| `progress` | Enrollments, node and checklist progress, placement, daily queue | 1 |
| `gamification` | XP ledger, streaks, freezes, day outcomes, pauses, achievements | 1 |
| `planning` | Jobs, shared cache, model calls, safety review, proposals | 2 |
| `islands` | Skills, islands, trees, planting, growth | 2 |
| `notifications` | In-app, Web Push, email, dispatcher | 2 |
| `community` | Discovery, forks, profiles, reports, exports, badges | 4 |

### Rules

- **Blueprint and progress stay separate.** Blueprint tables never hold user progress, and progress refers to blueprint work by stable keys (§5).
- **Versions are immutable.** An edit or re-plan inserts a new `roadmap_versions` row. No code path updates nodes or edges in place (§2).
- **Lock order is user row, then enrollment row** (with islands: user, roadmap, enrollment, island, tree). Completion, rollover, pause and acceptance all follow it, so they serialize without deadlocking (§5.3, §6.4).
- **No locks during planning or model calls.** Capture revisions in a short transaction, release, do the work, then compare revisions on acceptance (§8).
- **Progress revision.** Increment `enrollments.progress_revision` on every change that could affect an open preview (§5.3).
- **Idempotency.** Use unique keys for XP, freeze events, day outcomes, notifications, generation requests and proposal acceptance. A replay succeeds with no side effects.
- **Tables.** Each has a UUID `id`, `created_at` and `updated_at` unless noted (§5).
- **API.** JSON under `/api`, errors as `{code, message, details}`. State changes use POST, or PUT for idempotent replacement (§11).
- **Access.** Check owner scope on every request. A signed-in user asking for someone else’s private item gets the same response as for a missing item.
- **Input safety.** Sanitize all user-authored text. Resource URLs allow only `http` and `https`, render with `rel="noopener noreferrer"`, and are never fetched by the server (§10).
- **Scheduled jobs.** Use Spring `@Scheduled` with ShedLock over JDBC, and make each job safe to run twice (§3, §13).
- **Time.** Store instants in UTC. Compute activity dates in the user’s timezone through one shared service with an injectable clock.

## Phase 1: Play a curated or manual roadmap

Phase 1 delivers a complete game loop with no AI: pick a template or build a roadmap, enroll, work the daily queue, unlock nodes and earn XP. Product supplies the templates while engineering builds the platform.

### 1.1 Foundations

- [ ] **1.1.1** Create the repository with the Java 21, Spring Boot 3.5 backend (C1), the React frontend and the module layout above (§3).
- [ ] **1.1.2** Set up CI to build, run unit and integration tests against a real PostgreSQL, and apply Flyway migrations from an empty database and from the previous release (§13).
- [ ] **1.1.3** Containerize the app. Provision managed PostgreSQL, a staging environment, and rolling or blue/green deploys (§13).
- [ ] **1.1.4** Turn on daily database backups and complete one test restore (§13).
- [ ] **1.1.5** Add the shared error envelope, request validation and exception mapping (§11).
- [ ] **1.1.6** Add structured logs with a request ID on every line, plus API latency metrics at p50 and p95 (§13).
- [ ] **1.1.7** Put tunable limits in configuration: 200 nodes, 1,000 edges, rate limits and default daily budget (§6.1).

### 1.2 Accounts and sessions

- [ ] **1.2.1** Create `users` with every column in §5.1 plus the daily budget (C2). Make username and email unique.
- [ ] **1.2.2** Build register, login and logout. Hash passwords with an adaptive algorithm and issue a new session ID at login.
- [ ] **1.2.3** Issue an HttpOnly, SameSite=Lax session cookie, Secure outside local development, with CSRF protection. Do not use JWT (§3).
- [ ] **1.2.4** Store sessions in PostgreSQL so logout revokes them and they survive a rolling deploy.
- [ ] **1.2.5** Build `GET` and `PATCH /me` for profile, timezone, daily budget and streak summary. Accept only valid IANA timezones.
- [ ] **1.2.6** Rate limit auth endpoints per IP and per user (§10).
- [ ] **1.2.7** Add the admin role and one shared owner-check component used by every write (§10).

### 1.3 Graph core

- [ ] **1.3.1** Define plain Java records for nodes, edges and graphs, with no framework imports (§3).
- [ ] **1.3.2** Reject any cycle using Kahn’s algorithm, and return the node keys in the cycle (§6.1, gate 1).
- [ ] **1.3.3** Require at least one terminal required goal. Require every node to be a goal or lead to one. Reject missing endpoints, self-edges and duplicate edges (gate 2).
- [ ] **1.3.4** Enforce the node and edge limits from configuration (gate 3).
- [ ] **1.3.5** Compute topological levels, critical path and parallel groups (gate 4).
- [ ] **1.3.6** Reject alternative prerequisite modes. Every prerequisite is mandatory in v1 (§6.2).
- [ ] **1.3.7** Return all failures together as `code`, `nodeKeys` and `message` (§6.1).
- [ ] **1.3.8** Implement unlock evaluation: a node unlocks when every predecessor is completed or credited by placement (§6.2).
- [ ] **1.3.9** Add property-based tests on random DAGs. Check that valid graphs pass, an injected cycle always fails, and unlock order never breaks a prerequisite (§13).

Gate 5, preserving frozen work, arrives with re-planning in package 3.1.

### 1.4 Roadmaps and versions

- [ ] **1.4.1** Create `roadmaps`, `roadmap_versions`, `nodes`, `edges`, `node_checklist_items` and `node_resources`, including the additions in C11 and C12 (§5.1).
- [ ] **1.4.2** Add unique constraints on `(version_id, node_key)`, `(version_id, from, to)`, checklist key per node, and `(roadmap_id, version_no)`.
- [ ] **1.4.3** Generate node and checklist keys on the server at creation, and preserve them across later versions (§2).
- [ ] **1.4.4** Build create, read, metadata update and delete for roadmaps (§11). Define what deletion does when enrollments exist: hide the roadmap and keep pinned versions readable to those learners.
- [ ] **1.4.5** Build `PUT /roadmaps/{id}/draft`. Validate the whole graph, insert a new version with its parent, and advance `latest_version_id` in one transaction. Reject a save based on an outdated version.
- [ ] **1.4.6** Compute `xp_value` on the server as `clamp(round(estimated_minutes / 5), 5, 100)`, and ignore any client value (§9.1).
- [ ] **1.4.7** Apply text sanitizing and the resource URL allowlist (§10).
- [ ] **1.4.8** Default new roadmaps to PRIVATE. Store all three visibility tiers now and open sharing in Phase 4.

### 1.5 Curated catalog and templates

- [ ] **1.5.1** Product: choose the first common goals, starting with C++ and DSA (§1).
- [ ] **1.5.2** Product: write each template with required outcomes, prerequisites, tiers, estimates, checklists and at least one resource per node.
- [ ] **1.5.3** Product: supply alternative resources by cost, language and level, so constraints can be met without changing outcomes.
- [ ] **1.5.4** Product: mark which nodes each starting level may be credited for, and write the prerequisite confirmation questions (C3).
- [ ] **1.5.5** Build `catalog_entries`, linking a goal, its aliases and its roadmap (C9). Curated roadmaps belong to a system account.
- [ ] **1.5.6** Load templates from versioned files in the repository through the same validation gates as user edits.
- [ ] **1.5.7** Set a review process: a content reviewer approves each template version before it becomes current.

### 1.6 Manual builder

Built. These screens stay as the test frontend. Their final look moves to 4.12 (C37).

- [ ] **1.6.1** Add an Edit Mode toggle to the canvas (§4.4).
- [ ] **1.6.2** Support adding, editing and deleting nodes, drawing and removing prerequisite edges, and marking required goals.
- [ ] **1.6.3** Support checklist items and resources, including reordering.
- [ ] **1.6.4** Mirror the server gates in the browser for instant feedback on cycles and orphans. The server stays authoritative (§12).
- [ ] **1.6.5** Map server errors to nodes by `nodeKeys` and highlight them.
- [ ] **1.6.6** Provide the same editing actions through forms, so a keyboard user never has to drag.
- [ ] **1.6.7** Warn before leaving with unsaved changes. Manual authoring has no quota (§4.1).

### 1.7 Placement, personalization and enrollment

- [ ] **1.7.1** Create `enrollments` with the pinned version, status, target date, daily minutes and progress revision. Create `node_progress`, `checklist_progress` and `placement_credits` (§5.2).
- [ ] **1.7.2** Build `POST /roadmaps/{id}/enroll`. Pin the current version without copying the roadmap, and record the plan source (§2, §7).
- [ ] **1.7.3** Apply placement credits first. Then make nodes with no unmet prerequisite AVAILABLE and all others LOCKED (§4.3.1).
- [ ] **1.7.4** Make placement credit award no XP, no qualifying activity and no completion bonus (§6.2, §8).
- [ ] **1.7.5** Pace the work across the daily budget. If required work exceeds the timeline, show the shortfall and offer a later date or a narrower goal (§4.1).
- [ ] **1.7.6** Select resources that meet the learner’s constraints. If none fits, say so and never drop a required outcome.
- [ ] **1.7.7** Reapply the same rules when the schedule changes (§4.1). Keep them deterministic and free of model calls.
- [ ] **1.7.8** Build `GET /enrollments` and `GET /enrollments/{id}` with node states.

### 1.8 Progress engine

- [ ] **1.8.1** Build start (AVAILABLE to IN\_PROGRESS) and abandon (IN\_PROGRESS to AVAILABLE, checklist kept) (§6.2, C5).
- [ ] **1.8.2** Build completion as one transaction, in this order (§6.4):
  1. Lock the user row, then the enrollment row with `SELECT … FOR UPDATE`.
  2. If the node is already COMPLETED, return 200 with no side effects.
  3. Check the node is IN\_PROGRESS, then set it COMPLETED.
  4. Write `xp_ledger` and update `users.total_xp`.
  5. Upsert `daily_activity_log` for the user’s local date.
  6. Evaluate outgoing edges and unlock qualified nodes.
  7. Check goal completion, then increment the progress revision.
- [ ] **1.8.3** Return 409 for any illegal transition, with the current state in `details`.
- [ ] **1.8.4** Build idempotent `PUT` for checklist items. Reject items on LOCKED nodes, and log qualifying activity for items of 5 minutes or more (§9.2).
- [ ] **1.8.5** Build reopen (C4). Unsatisfied downstream nodes in LOCKED or AVAILABLE revert to LOCKED. Those IN\_PROGRESS or COMPLETED stay and gain the `prerequisite_reopened` flag (§6.4).
- [ ] **1.8.6** Clear the flag when the prerequisite is completed again.
- [ ] **1.8.7** Set the enrollment COMPLETED when all designated goal nodes are satisfied. Recompute the status when a goal is reopened (§8).

### 1.9 XP ledger and levels

- [ ] **1.9.1** Create the append-only `xp_ledger` with the unique key in C8. Block updates and deletes at the database level, except through account deletion.
- [ ] **1.9.2** Award node XP once per enrollment. Reopening neither removes XP nor allows a second award (§6.4, §9.1).
- [ ] **1.9.3** Award +50 for a tier boundary (C7) and +200 for roadmap completion, once each. Placement alone earns neither (§8).
- [ ] **1.9.4** Compute level as `floor(sqrt(total_xp / 100)) + 1` (§9.1).
- [ ] **1.9.5** Add a reconciliation job that compares `users.total_xp` with the ledger sum and alerts on a difference.

### 1.10 Daily queue

- [ ] **1.10.1** Rank AVAILABLE and IN\_PROGRESS work across all active enrollments (§6.3):

```
score = 3 × criticalPathWeight   longest remaining path through the node, normalized 0–1
      + 2 × deadlineUrgency      target date against remaining work, 0–1 (C13)
      + 1 × inProgressBonus      1 if already started
```

- [ ] **1.10.2** Fill the remaining minutes of the user-level budget. Prefer work that fits, then break ties by estimate and stable key.
- [ ] **1.10.3** Offer a timed partial session when a node is larger than the remaining budget. A partial session does not complete the node.
- [ ] **1.10.4** Return distinct empty states for a spent budget and for no eligible work.
- [ ] **1.10.5** Build `GET /me/daily` for the combined queue. `GET /enrollments/{id}/daily` filters that same queue (§12).
- [ ] **1.10.6** Make ranking deterministic: the same input always gives the same order.

### 1.11 Frontend

Built. These screens stay as the test frontend. Their final look moves to 4.12 (C37). The final skill tree drawing is 4.12.4 and the final accessibility check 4.12.7.

- [ ] **1.11.1** Build the app shell, routing, auth pages and a query cache such as TanStack Query (§12).
- [ ] **1.11.2** Build the dashboard: active enrollments, XP and level, today’s queue, and entry points for template and manual creation. The AI entry and streak arrive in Phase 2 (§4.5).
- [ ] **1.11.3** Build the Skill Tree as SVG, with ELK or Dagre layout in a Web Worker (§12).
- [ ] **1.11.4** Give the four node states distinct styles that do not rely on color alone. Dim inactive branches and highlight the critical path (§4.3).
- [ ] **1.11.5** Build the side drawer with checklist, estimate, resources and node actions.
- [ ] **1.11.6** Build the Daily Quest view with the budget used and remaining, partial sessions and empty states.
- [ ] **1.11.7** Build list mode as a full alternative to the graph, and make it the default on narrow screens (§12).
- [ ] **1.11.8** Add full keyboard navigation of the graph and ARIA labels for each node’s state (§4.3).
- [ ] **1.11.9** Use optimistic updates for completion, with rollback on error (§12).
- [ ] **1.11.10** Build the enrollment flow: starting level, budget, target date, resource constraints and any shortfall message.

### 1.12 Exit gate

The 200-node drawing speed in 1.12.6 is checked in 4.12.8 (C37). The API and daily-view timings stay here.

- [ ] **1.12.1** A user signs up, enrolls in a curated roadmap and finishes a daily session. Playwright covers this end to end.
- [ ] **1.12.2** A user builds, validates and plays a manual roadmap with zero model calls.
- [ ] **1.12.3** Two prerequisites completed at the same moment unlock the next node exactly once, across repeated runs against real PostgreSQL.
- [ ] **1.12.4** Repeating a completion request changes nothing and returns 200.
- [ ] **1.12.5** Release acceptance test 1 passes.
- [ ] **1.12.6** A 200-node graph renders in under 1 second on a mid-range laptop. API p95 is under 300 ms and median daily-view load is under 500 ms (§1, §13).
- [ ] **1.12.7** Estimate Phases 2 to 4 against measured team capacity (§14).

## Phase 2: Custom planning and progress

Phase 2 adds custom plans from an LLM, with cost control and safety review, plus streaks, pauses and in-app notifications. It depends on the Phase 1 validator, enrollment flow and activity log.

### 2.1 Job infrastructure

- [ ] **2.1.1** Create `generation_jobs` with kind, status, attempts, input, result version and error (§5.3). Add the client request key, lease owner, lease expiry and deadline.
- [ ] **2.1.2** Let workers claim jobs with a lease, using `FOR UPDATE SKIP LOCKED`. Renew the lease while working.
- [ ] **2.1.3** Recover expired leases, counting the lost attempt toward the total of three (§7).
- [ ] **2.1.4** Return the existing job when the same user repeats a client request key.
- [ ] **2.1.5** Build `GET /jobs/{id}` and optional SSE at `/jobs/{id}/events`, both owner-only (§11).
- [ ] **2.1.6** Put the job ID on every log line the job writes (§13).

### 2.2 Goal matching and shared cache

The project plan (§4.1, §5.3, §7, §14 and release test 2) still says the cache is private to one user. The user chose a
shared cache; design record 0031 overrides the project plan on this.

- [ ] **2.2.1** Match each goal against the curated catalog first, and reuse the template when one exists (§7, step 1). Show the match and let the user continue to a custom plan if it is wrong.
- [ ] **2.2.2** Create the shared cache, keyed by the topic the user confirmed, the constraints that change the plan’s content (starting level, resource language and cost), model, generator version, validation version and safety-policy version. Daily minutes and target date are not in the key: enrollment adjusts for them (1.7). Match exactly, never by similarity (0031).
- [ ] **2.2.3** Cache only the validated, safety-approved blueprint as generated, never progress or a user’s edits. Never cache an unsafe or unvalidated draft.
- [ ] **2.2.4** Share only plans generated from nothing personal: the confirmed topic and the structured constraints, never the raw goal text or free-text constraints. A request with free-text constraints, or a health-adjacent one, is generated for that user alone and not cached.
- [ ] **2.2.5** Give catalog matches and cache hits zero generation allowance. Store the plan source and pinned version (§7). A cache hit gives the user their own private copy.
- [ ] **2.2.6** Contribute a plan to the cache only if the user opts in; using a cached plan needs no consent. Opt-in needs acceptance of the current policy version (2.2.8). A shared entry holds nothing that identifies who made it; a separate private contribution record links the two, only for withdrawal and the log, and is never returned. Test: without opt-in or current acceptance nothing is shared, and no response or entry identifies the contributor.
- [ ] **2.2.7** Expire entries after a configurable period (90 days, placeholder), stop serving them when any key version changes, and let an operator withdraw a bad entry. A configuration switch turns sharing and cache hits off. Count hits and misses, to show what the cache saves. Test: expired, outdated, withdrawn and switched-off entries are never served.
- [ ] **2.2.8** (Product and build) Describe the shared cache in the privacy policy and terms users accept in the app: what is shared, that it is opt-in, that no personal details go into a shared plan, that health plans are never shared, the 90-day expiry, how to opt out, and that copies others already made stay. Store which version each user accepted and when. If this wording changes, they must accept again before anything more of theirs is shared. A person writes and approves the text; sharing stays off until it exists. This brings the cache’s part of 4.10.4 forward. Test: an old acceptance blocks sharing until renewed, and using the app is not blocked.
- [ ] **2.2.9** Let a user opt out at any time. Sharing stops at once and their entries leave the cache, as they do on account deletion. Copies others already made stay. Test: after opting out or deletion, the same request misses; a request in flight shares nothing.
- [ ] **2.2.10** Before anything is shared, show the exact topic, and keep private any topic that is over a length limit, holds contact details or links, or is health-adjacent. Check the generated plan for the same before caching. When in doubt, do not share. Test: an adversarial set of topics and outputs never reaches the cache.
- [ ] **2.2.11** Let a user report a plan that came from the cache. A reported entry stops being served until an operator restores or withdraws it. Rate limit reports. Test: after a report the same request misses, and only an owner of a copy can report it.
- [ ] **2.2.12** Log what was shared, served, reported and withdrawn, with time and versions and without raw user text. Deleting an account removes its link from the log. Test: each event is logged once and no log entry holds goal or constraint text.

### 2.3 Allowance and accounting

- [ ] **2.3.1** Create a model-specific allowance per user. Reserve it atomically with job creation (§7, step 2).
- [ ] **2.3.2** Consume the reservation on success, and release it exactly once on failure, timeout or cancellation (§7, step 4).
- [ ] **2.3.3** Write one `ai_usage` row per attempt with model, attempt number, tokens, cost and outcome, including failures (C17).
- [ ] **2.3.4** Set per-job token caps and a configurable spend limit (§15).
- [ ] **2.3.5** Enforce operational rate limits separately from allowance, per IP and per user (§7, §10).
- [ ] **2.3.6** Use internal allowance values for now. Published tiers wait for measured cost in package 4.10 (§16).

### 2.4 Generation worker

- [ ] **2.4.1** Choose the provider and supported models (C15), and call them through Spring AI with typed Java records (§3).
- [ ] **2.4.2** Version the generator prompt. Pass goal and constraint text as delimited data, never as instructions (§10).
- [ ] **2.4.3** Check each draft in order: schema, graph gates, feasibility, resource constraints, content safety (§7, step 3).
- [ ] **2.4.4** On failure, retry with the structured errors. Allow three attempts total, 60 seconds per call and three minutes per job (§7, step 4).
- [ ] **2.4.5** Assign node and checklist keys and XP values on the server, not from model output.
- [ ] **2.4.6** Check plausibility: total work against timeline, estimate ranges and duplicate nodes (§15).
- [ ] **2.4.7** Apply the URL allowlist to generated resources. The server never fetches them, so label them as unverified in the preview.
- [ ] **2.4.8** Build contract tests from recorded outputs: valid, malformed, truncated, cyclic, oversized and adversarial (§13).

### 2.4b Users' own provider keys

Added at the user's request; a design record overrides §4.1 and §7 on allowance.

- [ ] **2.4b.1** Store one key per user and provider, encrypted and bound to its owner, with a versioned secret kept outside the database. Test: a row copied to another user cannot be decrypted, and rotation loses no key.
- [ ] **2.4b.2** Let a user add, replace and remove a key. Check it with the provider at a fixed address first, and never return it. Test: checks are rate limited, and a refused key is not saved.
- [ ] **2.4b.3** Let a request choose our key or the user's own, with a supported model. Read the key by the job's owner at each provider call, and share no client between calls. Test: a job never uses another user's key or falls back to ours.
- [ ] **2.4b.4** Keep own-key jobs out of our allowance and spend limit, but limit them per user and per key and record their usage. Do not share their plans. Test: simultaneous requests cannot pass the limits.
- [ ] **2.4b.5** Prove isolation with many users' jobs at once, and that no key appears in logs, errors, metrics, job data or responses.

### 2.5 Safety review

- [ ] **2.5.1** Write a versioned safety policy that defines health-adjacent goals, blocked content and bounded targets (§10).
- [ ] **2.5.2** Classify the goal and constraints before generation, and the draft after it.
- [ ] **2.5.3** For health-adjacent plans, require a disclaimer node and bounded targets. Show a “consult a professional” prompt when a medical condition is mentioned (§10).
- [ ] **2.5.4** Block failing drafts from both preview and cache. Return a clear, non-technical reason (§7).
- [ ] **2.5.5** Have a qualified reviewer approve the health bounds and wording before release.

### 2.6 Preview and acceptance

- [ ] **2.6.1** Build `POST /roadmaps/generate`, returning 202 with a job ID (§11).
- [ ] **2.6.2** Store the result as an owner-only preview with an expiry (§7, step 5).
- [ ] **2.6.3** Build `POST /jobs/{id}/accept`. Pin the version and start the enrollment in one transaction, exactly once (§12).
- [ ] **2.6.4** Build preview rejection (C16). Expired and rejected previews can never activate a plan.
- [ ] **2.6.5** Measure submission-to-preview time separately for curated plans, cache hits and fresh generations. Track acceptance and first completion separately (§7, step 6).

### 2.7 Node expansion

- [ ] **2.7.1** Add an EXPAND job that turns one node into sub-nodes and counts against allowance (§4.4).
- [ ] **2.7.2** Validate the merged graph, keep surrounding prerequisites intact, and show the change before saving.
- [ ] **2.7.3** Save an accepted expansion as a new version through the normal draft path.

### 2.8 Streaks and freezes

- [ ] **2.8.1** Create `day_outcomes`, unique on user and local date, with active, paused, freeze used or missed (§5.3).
- [ ] **2.8.2** Create `streak_freeze_events` with unique keys for each grant and each use (§5.3).
- [ ] **2.8.3** Count a day when the user completes a node or checklist item of 5 minutes or more. Re-completing after a reopen does not count again (§9.2).
- [ ] **2.8.4** On the first qualifying activity, increment if the last active date was yesterday or the gap is covered. Otherwise reset to 1. Update the longest streak.
- [ ] **2.8.5** Build the hourly rollover job for users whose local midnight just passed. For each missed day apply a pause first, then one freeze, then reset (§9.2).
- [ ] **2.8.6** Settle outstanding days inside the completion transaction too, so activity just after midnight never races the hourly job.
- [ ] **2.8.7** Catch up every unprocessed date after downtime, in date order.
- [ ] **2.8.8** Grant one freeze per 500 XP, hold at most two, and apply them automatically (§9.2, C18).
- [ ] **2.8.9** Build a rebuild command that recomputes streaks from activity and day outcomes, then reports any difference (§5.3).
- [ ] **2.8.10** Handle and test timezone changes: recorded dates never change, and one local date never counts twice.
- [ ] **2.8.11** Test across UTC offsets, both daylight-saving changes, pauses, freezes and replays (§13).

### 2.9 Rest Mode

- [ ] **2.9.1** Create `pause_periods` for one enrollment or all, with a 30-day maximum (§4.6).
- [ ] **2.9.2** Build `POST /pauses` and `DELETE /pauses/{id}`. Reject overlapping pauses, and record an early end.
- [ ] **2.9.3** During a pause, freeze deadlines, hide paused work from the queue and suppress reminders (§4.6).
- [ ] **2.9.4** When it ends, move deadlines forward by the actual pause length, once.
- [ ] **2.9.5** Preserve the streak during an all-enrollment pause. For a single-enrollment pause, apply C14.

### 2.9b Island core

- [ ] **2.9b.1** Create `island-core` with no framework, and extend the ban check to it.
- [ ] **2.9b.2** Generate land from seed, generator version and size, with integers only. Test: each size contains the one before, land is connected, and stored examples match on Windows and Linux.
- [ ] **2.9b.3** Add grass, bushes, and sometimes stones and trails. Test: growing never moves or removes an object.
- [ ] **2.9b.4** Check a planting spot and guarantee room for the next tree. Test: with trees placed as badly as possible, a spot always remains.
- [ ] **2.9b.5** Compute island size, tree percentage, stage and ocean position. Test: no input lowers a stored value; zero work gives 0.
- [ ] **2.9b.6** Run property tests over random seeds and sizes up to the limit. Test: no tree is ever in water and no two islands touch.

### 2.9c Skills and islands

Follow-up to 1.2, 1.5, 1.7 and 2.6.

- [ ] **2.9c.1** Create `islands`. Give each new account a starter island in the registration transaction, and backfill existing accounts. Test: a failed registration leaves none.
- [ ] **2.9c.2** Add an optional suggested skill to template files and `GET /catalog`.
- [ ] **2.9c.3** Require a skill when a run starts, by enrolling or accepting a preview, and clean the name (C26). Test: two starts naming the same new skill make one island; another user's island gives 404; no model is called.
- [ ] **2.9c.4** Build the ocean, island and list reads. Test: owner only, and the list holds every tree.
- [ ] **2.9c.5** Measure island reads at 500 trees. Test: p95 under 300 ms.

### 2.9d Trees and growth

Follow-up to 1.7 and 1.8.

- [ ] **2.9d.1** Create `trees` and `growth_events`. Give a sapling when a run starts, never when a draft is saved, and backfill existing runs.
- [ ] **2.9d.2** Build planting. Test: the same sapling planted twice, also at the same moment, gives one tree; water, crowded, dead and another user's cases are refused.
- [ ] **2.9d.3** Add growth to the completion transaction (1.8.2) in the same lock order. Test: two tasks finished together each count once; a replay adds nothing; no layout is generated; placement adds nothing.
- [ ] **2.9d.4** Bloom on COMPLETED and die on abandoning. Test: reopening keeps the bloom, percentage and island size; placement alone never blooms.
- [ ] **2.9d.5** Extend the 1.9.5 reconciliation to compare island minutes with growth events.

### 2.9e Tree deadlines

Needs 2.8, 2.9 and 2.9d.

- [ ] **2.9e.1** Write the deadline rule as one pure function of dates and pauses.
- [ ] **2.9e.2** Settle a passed deadline first in completion, enrollment changes, planting, timezone changes and pause changes.
- [ ] **2.9e.3** Add tree deaths to the rollover job (2.8.5, 2.8.7), including users with no streak to settle.
- [ ] **2.9e.4** Give a new sapling when a new target date is set after a death.
- [ ] **2.9e.5** Make reads show the state by date before the job has run.
- [ ] **2.9e.6** Test the last day, UTC offsets, both daylight-saving changes, timezone changes, pauses before, across and after the date, moved and removed dates, and a job that runs late or twice.

### 2.10 Achievements and in-app notifications

- [ ] **2.10.1** Product: define the badge catalog and its criteria (C19).
- [ ] **2.10.2** Create `achievements` and `user_achievements`, and award each badge at most once.
- [ ] **2.10.3** Create `notifications` with a unique `dedupe_key` and the five types in §5.3.
- [ ] **2.10.4** Send in-app NODE\_UNLOCKED and MILESTONE notifications after the progress transaction commits.
- [ ] **2.10.5** Build `GET /notifications` and `POST /notifications/read`, with an unread count.
- [ ] **2.10.6** Create `notification_preferences` with per-category mutes (§9.4, C22), and build its `GET` and `PUT` endpoints.

### 2.11 Frontend

Screens here are plain test screens: labelled HTML controls that prove the feature works. Their final look is in 4.12 (C37).

- [ ] **2.11.1** Build the goal form: goal, timeline, daily budget, starting level, and resource or dietary constraints.
- [ ] **2.11.2** Show job progress, and keep it after the user leaves and returns.
- [ ] **2.11.3** Build the preview with graph, list, estimates, disclaimers, accept and reject.
- [ ] **2.11.4** Show remaining allowance, and always offer the free manual path beside it.
- [ ] **2.11.5** Add streak, freezes, Rest Mode controls and the notification bell. Use supportive wording for missed days (§15).
- [ ] **2.11.6** Add the shared-cache screens: offer a matching ready-made roadmap, show the exact topic before anything is shared, opt in and out, report a cached plan, and accept a changed policy (2.2).
- [ ] **2.11.7** Add the key screen (add, replace, remove, status, data notice) and the choice of key and model on the goal form. Never keep a key in the browser after saving.
- [ ] **2.11.8** Add a flat top-down island map where the user can plant a tree, with the list version beside it. Planting also works by typing a cell.
- [ ] **2.11.9** Choose or name a skill when starting a run, and show the ocean list and unplanted saplings.

### 2.12 Observability

- [ ] **2.12.1** Record generation success rate, retries per job, token spend, job duration and scheduler lag (§13).
- [ ] **2.12.2** Alert on job failure rate, stuck leases, spend limit and rollover lag.

### 2.13 Exit gate

- [ ] **2.13.1** Unsafe drafts are unreachable through the preview, cache, job endpoint and roadmap endpoint.
- [ ] **2.13.2** Every failure path releases its reservation exactly once, including a worker killed mid-job.
- [ ] **2.13.3** Replaying midnight processing leaves streaks and freeze balances unchanged.
- [ ] **2.13.4** Release acceptance tests 2 and 4 pass.
- [ ] **2.13.5** On a representative goal set, at least 95% of custom jobs give a valid preview within the retry budget, with p90 under two minutes (§7).
- [ ] **2.13.6** Planting, growth, blooming and death work end to end in Playwright on the test screens.
- [ ] **2.13.7** Replaying completions, planting and rollover changes no tree or island.
- [ ] **2.13.8** Release acceptance test 6, steps 1 to 4 and 6, passes.

## Phase 3: Changes and retention

Phase 3 lets a learner change a plan mid-way without losing earned progress, then brings them back with reminders. It depends on stable keys and the progress revision from Phase 1, and on jobs and previews from Phase 2.

### 3.1 Re-plan proposals

- [ ] **3.1.1** Create `plan_proposals` with owner, enrollment, kind, base version, progress revision, candidate version, status and expiry (§5.3).
- [ ] **3.1.2** Build `POST /enrollments/{id}/recalculate`. Capture version, progress revision and new constraints in a short transaction, then release locks (§8, step 1).
- [ ] **3.1.3** For curated plans, recalculate pacing and resources with rules only, and no model call.
- [ ] **3.1.4** For custom plans, allow a REPLAN job to regenerate unfinished work under the Phase 2 allowance, retry and safety rules.
- [ ] **3.1.5** Freeze completed, placement-credited and in-progress work with its prerequisite history (§8, step 2).
- [ ] **3.1.6** Let users explicitly release started work, after showing the affected checklist.
- [ ] **3.1.7** Add validation gate 5: frozen content and prerequisites must be unchanged, while outgoing edges into unfinished work may change (§6.1).
- [ ] **3.1.8** Store the result as a private version with `created_by` REPLAN and `enrollment_scope_id`. Never advance the public latest-version pointer (§8, step 5).

### 3.2 Preview and diff

- [ ] **3.2.1** Compare base and candidate by stable node and checklist keys.
- [ ] **3.2.2** Show added, removed and changed work, estimates, resources and progress effects (§8, step 3).
- [ ] **3.2.3** Show any progress that would be archived.
- [ ] **3.2.4** Keep proposals readable only by their owner.

### 3.3 Accept and reject

- [ ] **3.3.1** Build accept and reject at `/enrollments/{id}/recalculate/{jobId}/…` (§11).
- [ ] **3.3.2** On accept, lock the enrollment and compare base version and progress revision. Return 409 on any mismatch and offer a fresh preview (§8, step 4).
- [ ] **3.3.3** When both match, pin the new version and recompute eligibility in the same transaction.
- [ ] **3.3.4** Apply each proposal at most once.
- [ ] **3.3.5** Prove by test that XP, badges and completed nodes are identical before and after (§4.2).
- [ ] **3.3.6** On accept, recompute the tree under the same locks. Test: neither tree nor island shrinks, and frozen work is not counted again.

### 3.4 Template migration

- [ ] **3.4.1** Tell enrolled learners when a newer template version exists. Keep them on their pinned version unless they opt in (§4.3.1).
- [ ] **3.4.2** Build `POST /enrollments/{id}/migrations` for preview and `POST /enrollments/{id}/migrations/{proposalId}/accept` (§12).
- [ ] **3.4.3** Reuse the re-plan diff, freeze and revision checks.
- [ ] **3.4.4** If a template drops a node the learner completed, archive that progress and keep its XP.
- [ ] **3.4.5** On accepting a migration, recompute the tree under the same locks, as in 3.3.6, including completed nodes the template dropped. Test: neither tree nor island shrinks, and no node is counted twice.

### 3.5 Rollback

- [ ] **3.5.1** Record every version change on an enrollment in a history table, with its time.
- [ ] **3.5.2** Build `POST /enrollments/{id}/rollback`, allowed for 14 days and only after the same revision check (§8, step 5).
- [ ] **3.5.3** Preview the rollback first (C21). Restore matching stable keys, and show unmatched progress that will be archived.
- [ ] **3.5.4** Keep all historical work and awards, including work done after the change.
- [ ] **3.5.5** Test change, more work, rollback, then change again. No XP event may appear twice.
- [ ] **3.5.6** On rollback, recompute the tree under the same locks, as in 3.3.6. Test: neither tree nor island shrinks, and change, more work, rollback, change again counts each node once.

### 3.6 Reminder dispatcher

- [ ] **3.6.1** Extend preferences with reminder time, timezone, active days and channels (§9.3).
- [ ] **3.6.2** Run the dispatcher every 5 minutes under ShedLock, selecting users whose local reminder time is in the window.
- [ ] **3.6.3** Skip users with no active enrollment, a completed day or an active pause. Recheck these just before sending.
- [ ] **3.6.4** Build the message from the top of the ranked daily queue.
- [ ] **3.6.5** Send one streak-at-risk nudge at a configurable time, 20:00 local by default, when the streak is 2 or more and nothing qualifies yet.
- [ ] **3.6.6** Use dedupe keys such as `DAILY_REMINDER:{user}:{date}`, so retries and multiple instances cannot duplicate.
- [ ] **3.6.7** Track delivery per channel, so one failed channel neither blocks nor repeats the others.
- [ ] **3.6.8** Handle daylight-saving changes: a skipped local time sends once at the next valid time, and a repeated one sends once.

### 3.7 Web Push

- [ ] **3.7.1** Generate VAPID keys and store the private key in the secret store.
- [ ] **3.7.2** Build a service worker for receiving pushes and opening the daily view.
- [ ] **3.7.3** Build `POST /push-subscriptions` and `DELETE /push-subscriptions/{id}`, one row per device (§3).
- [ ] **3.7.4** Ask for browser permission only after the user turns push on.
- [ ] **3.7.5** Remove a subscription when the push service returns 404 or 410 (§9.3).
- [ ] **3.7.6** Restrict push endpoints to known push services, since the server calls them.

### 3.8 Email

- [ ] **3.8.1** Configure `JavaMailSender` and domain authentication (SPF, DKIM and DMARC).
- [ ] **3.8.2** Verify the address before turning on the email channel (C24).
- [ ] **3.8.3** Send digests only, with one-click unsubscribe and a footer carrying the sender’s physical address (§9.3).
- [ ] **3.8.4** Make unsubscribe work without signing in, using a signed token limited to that action (C22).
- [ ] **3.8.5** Stop sending to addresses that bounce or complain.

### 3.9 Frontend and monitoring

Screens here are plain test screens: labelled HTML controls that prove the feature works. Their final look is in 4.12 (C37).

- [ ] **3.9.1** Build the Recalculate Path flow: constraints, waiting state, diff, accept and reject.
- [ ] **3.9.2** Handle 409 by explaining that progress changed and offering a refreshed preview.
- [ ] **3.9.3** Build the migration prompt and the rollback option, showing the days left.
- [ ] **3.9.4** Build settings for reminder time, timezone, days, channels, mutes and devices.
- [ ] **3.9.5** Record notification delivery and dispatcher lag, and alert on lag (§13).
- [ ] **3.9.6** Record day-7 retention of users with reminders enabled (§1).

### 3.10 Exit gate

- [ ] **3.10.1** A stale preview always returns 409 and changes nothing.
- [ ] **3.10.2** Earned progress survives acceptance, migration and rollback.
- [ ] **3.10.3** Reminders go only to consented channels, at the right local time, and at most once per user and date.
- [ ] **3.10.4** Release acceptance test 3 passes.
- [ ] **3.10.5** Release acceptance test 6, step 5, passes.

## Phase 4: Public release

Phase 4 opens the platform to the public, so permissions, moderation, privacy and launch decisions carry as much weight as features. Finish the first six packages before the hardening and launch packages.

Screens here are plain test screens: labelled HTML controls that prove the feature works. Their final look is in 4.12 (C37).

### 4.1 Sharing and visibility

- [ ] **4.1.1** Open the PRIVATE, UNLISTED and PUBLIC tiers to users (§4.3.1).
- [ ] **4.1.2** Generate share tokens as 128-bit random, URL-safe values, and let owners rotate them (§10, C23).
- [ ] **4.1.3** Resolve UNLISTED roadmaps only through a valid token. Rotation revokes old links at once.
- [ ] **4.1.4** Keep enrollment-scoped and older private versions invisible, even when their roadmap is public.
- [ ] **4.1.5** Define what happens when a public roadmap becomes private: existing enrollments continue, and new access stops.

### 4.2 Discovery

- [ ] **4.2.1** Build `GET /discover` with search, tag and page parameters, covering PUBLIC roadmaps only (§11).
- [ ] **4.2.2** Add tags and PostgreSQL full-text search indexes (C9).
- [ ] **4.2.3** Remove unpublished or hidden roadmaps from results immediately.
- [ ] **4.2.4** Build the discovery page and public roadmap page, with separate Start This Quest and Fork actions.

### 4.3 Forking

- [ ] **4.3.1** Build `POST /roadmaps/{id}/fork`. Copy the latest version, regenerate node keys and store `forked_from_roadmap_id` (§4.3.1).
- [ ] **4.3.2** Remap edges, checklist items and resources to the new keys. Copy no progress, and start the fork as PRIVATE.
- [ ] **4.3.3** Show attribution to the original, or “deleted user” when the author’s account is gone (§10).
- [ ] **4.3.4** Notify the author with FORK\_RECEIVED, batched to one per hour per roadmap (§9.4).
- [ ] **4.3.5** Rate limit forks per IP and per user.

### 4.4 Public profiles

- [ ] **4.4.1** Build `GET /u/{username}` with completed trees, badges, public stats and authored roadmaps (§4.5).
- [ ] **4.4.2** Make every section opt-in and off by default (§10).
- [ ] **4.4.3** Return only opted-in fields from the API, not merely hide them in the page.
- [ ] **4.4.4** Reserve system names and define username change rules.

### 4.5 Moderation

- [ ] **4.5.1** Build `POST /reports` and a report button on public roadmaps (§10).
- [ ] **4.5.2** Build the admin queue with review, dismiss and unpublish actions, limited to the admin role.
- [ ] **4.5.3** Record who took each moderation action, when and why.
- [ ] **4.5.4** Name the person or team that works the queue, and set a target response time.

### 4.6 Exports, badges and themes

- [ ] **4.6.1** Build `GET /roadmaps/{id}/export` in Markdown and JSON for any roadmap the user owns or can read (§4.7).
- [ ] **4.6.2** Rate limit exports, and leave out private progress and constraints.
- [ ] **4.6.3** Build `GET /badge/{enrollmentToken}.svg` with title, completion percentage and streak, from a fixed template with escaped values.
- [ ] **4.6.4** Cache badges. Use a separate random token the owner can revoke, and make badges opt-in.
- [ ] **4.6.5** Store and validate `theme_key`. Themes never affect backend logic (§4.7). The three themes are built in 4.12.6.
- [ ] **4.6.6** Contrast in every theme is checked in 4.12.6.

### 4.7 Privacy and data rights

- [ ] **4.7.1** Map the data flow for goal text, free-text constraints, cached plans, model providers and backups (§16).
- [ ] **4.7.2** Set a retention period for each store, including logs, jobs, previews and backups.
- [ ] **4.7.3** Build personal data export.
- [ ] **4.7.4** Build full account deletion. Cascade through personal data and keep anonymized fork attribution (§10).
- [ ] **4.7.5** Verify deletion in every store, including the shared cache, and define how a restored backup reapplies past deletions.
- [ ] **4.7.6** Confirm the model provider’s retention and training terms for goal text.
- [ ] **4.7.7** Have legal counsel confirm consent, retention, export and deletion duties for the chosen markets.
- [ ] **4.7.8** Leave provider keys out of the export, delete them with the account, and delete them again after a backup restore.
- [ ] **4.7.9** Include islands, trees and growth events in the data export.
- [ ] **4.7.10** Delete them with the account, and again after a backup restore.

### 4.8 Security hardening

- [ ] **4.8.1** Run a permission matrix: anonymous, owner, other user, token holder and admin against every endpoint.
- [ ] **4.8.2** Confirm rate limits on auth, generation, fork and export (§10).
- [ ] **4.8.3** Set a content security policy, and test stored script injection in every user-authored field. Repeat on the final screens (4.12.10).
- [ ] **4.8.4** Add password reset (C24).
- [ ] **4.8.5** Remove personal data from logs where possible, and scan dependencies and secrets in CI.
- [ ] **4.8.6** Commission an independent security review.

* [ ] **4.8.7** Put the backend on a supported Spring release before launch: buy Spring Boot 3.5 support, or upgrade to 4.x with a matching Spring AI version and rerun every gate (C1).

### 4.9 Performance, accessibility and operations

- [ ] **4.9.1** Load test: p95 API latency under 300 ms excluding AI jobs, and median daily view under 500 ms, island reads included. Repeat on the final screens (4.12.8).
- [ ] **4.9.2** List mode and forms work for 200 nodes and 1,000 edges. The keyboard and screen-reader test is 4.12.7.
- [ ] **4.9.3** Restore a staging backup, and record the time taken and the data verified.
- [ ] **4.9.4** Write runbooks for job failures, dispatcher lag, model outage, spend limit, restore and bad deploys.
- [ ] **4.9.5** Test a rolling deploy with jobs in flight and signed-in users.

### 4.10 Launch decisions

- [ ] **4.10.1** Measure cost per successful custom generation for each supported model, including failed attempts and retries (§16).
- [ ] **4.10.2** Set free and paid allowances, prices and spend limits from those measurements before publishing tiers.
- [ ] **4.10.3** Select service regions and intended age groups.
- [ ] **4.10.4** Publish terms, privacy notice and content rules, including the no-medical-advice statement.
- [ ] **4.10.5** Record every launch decision with its owner and date.

### 4.11 Exit gate: backend ready

Public launch waits for 4.13.

- [ ] **4.11.1** Permission, deletion and restore tests pass (§14). Accessibility is tested in 4.13.1.
- [ ] **4.11.2** Every launch decision in §16 is recorded.
- [ ] **4.11.3** Release acceptance tests 1 to 4 and 6, and test 5 steps 3 to 5, pass on the release candidate.
- [ ] **4.11.4** Playwright covers generate, play, re-plan and fork in one run on the test screens (§13).
- [ ] **4.11.5** Dashboards for the success metrics are live before the first public user.

### 4.12 Final frontend

**Blocked: waiting for assets and design details.**

- [ ] **4.12.1** Check the delivered models and design against [assets/asset-list.md](assets/asset-list.md).
- [ ] **4.12.2** Choose the 3D library with the user's approval, and record why.
- [ ] **4.12.3** Give every screen from 1.6, 1.11, 2.11, 3.9 and Phase 4 its final look.
- [ ] **4.12.4** Draw the final skill tree: SVG, layout in a worker, four states distinct without colour, dimmed inactive branches, critical path (§4.3, §12).
- [ ] **4.12.5** Draw the ocean, islands and trees in 3D from the existing API. A missing model shows a stand-in. No backend change.
- [ ] **4.12.6** Build Sakura Branch, Minimalist Blueprint and Arcane Constellation as CSS variables and swappable node and edge components keyed by `theme_key`, and check contrast in each (§4.7).
- [ ] **4.12.7** Test accessibility: keyboard, ARIA labels, list mode as the narrow-screen default, a screen reader, 200 nodes with 1,000 edges, island lists and reduced motion.
- [ ] **4.12.8** Test drawing speed: 200 nodes under 1 second on a mid-range laptop, median daily view under 500 ms, and an island target agreed first.
- [ ] **4.12.9** Review all wording for missed days and dead trees as supportive (§15).
- [ ] **4.12.10** Repeat the content security policy, script injection and dependency checks.

### 4.13 Final frontend gate and public launch

- [ ] **4.13.1** Accessibility and drawing-speed tests pass.
- [ ] **4.13.2** All six release acceptance tests pass on the release candidate with the final frontend.
- [ ] **4.13.3** Playwright covers generate, play, plant, re-plan and fork on the final screens.
- [ ] **4.13.4** Every requirement moved to 4.12 is met.
- [ ] **4.13.5** Launch decisions are still current. Public launch opens only now.

## Data model by phase

Each table is created in the phase that first uses it. The last column lists only what §5’s tables do not already show.

| Table | Phase | Beyond the §5 column list |
| --- | --- | --- |
| `users` | 1 | Daily budget; profile section settings in Phase 4 |
| `roadmaps` | 1 | Tags in Phase 4 |
| `roadmap_versions` | 1 | Unique roadmap and version number |
| `nodes` | 1 | Unique version and node key |
| `edges` | 1 | None |
| `node_checklist_items` | 1 | Stable `checklist_key` |
| `node_resources` | 1 | Cost, language, level (C12) |
| `catalog_entries` | 1 | New (C9): goal, aliases, roadmap, active flag |
| `enrollments` | 1 | `progress_revision`, plan source; badge token in Phase 4; island in Phase 2 (C26) |
| `node_progress` | 1 | `prerequisite_reopened` flag |
| `checklist_progress` | 1 | `checklist_key` (C11) |
| `placement_credits` | 1 | New: enrollment, node key, basis |
| `xp_ledger` | 1 | Unique award key (C8) |
| `daily_activity_log` | 1 | Qualifying-activity flag |
| `generation_jobs` | 2 | Client request key, lease, deadline, preview expiry, key source (C25) |
| `ai_usage` | 2 | Model, attempt, cost, outcome (C17), key source (C25) |
| `user_api_keys` | 2 | New (C25): encrypted key per user and provider, secret version, status |
| `ai_allowances` | 2 | New: per user and model, with reservations |
| `plan_cache` | 2 | New: shared key parts, policy versions, blueprint, expiry, state; no user link |
| `cache_contributions` | 2 | New: private link from user to entry, for withdrawal |
| `cache_events` | 2 | New: shared, served, reported, withdrawn; no raw user text |
| `policy_acceptances` | 2 | New: user, policy version, time |
| `day_outcomes` | 2 | New: unique user and local date |
| `streak_freeze_events` | 2 | New: unique grant and use events |
| `pause_periods` | 2 | None |
| `islands` | 2 | New (C26 to C29): owner, skill, seed, generator version, size, completed minutes, ocean position |
| `trees` | 2 | New (C30 to C34): run, island, state, percentage, cell, end reason |
| `growth_events` | 2 | New (C31): run, node key, minutes |
| `achievements`, `user_achievements` | 2 | Criteria; unique user and badge |
| `notifications` | 2 | Per-channel delivery status in Phase 3 |
| `notification_preferences` | 2 | `muted_types` (C22) |
| `plan_proposals` | 3 | New: base version, progress revision, status, expiry |
| `enrollment_version_history` | 3 | New: supports the 14-day rollback |
| `push_subscriptions` | 3 | None |
| `reports` | 4 | Reviewer, action, time |

ShedLock and server sessions also need their own library tables: sessions in Phase 1, ShedLock with the first scheduled job.

## API by phase

All paths sit under `/api`. The first table is the project plan’s contract (§11 and the additions in §12), placed in phases.

| Endpoint | Phase | Package |
| --- | --- | --- |
| `POST /auth/register`, `/auth/login`, `/auth/logout` | 1 | 1.2 |
| `GET`, `PATCH /me` | 1 | 1.2 |
| `POST /roadmaps` | 1 | 1.4 |
| `GET`, `PATCH`, `DELETE /roadmaps/{id}` | 1 | 1.4 |
| `PUT /roadmaps/{id}/draft` | 1 | 1.4 |
| `POST /roadmaps/{id}/enroll` | 1 | 1.7 |
| `GET /enrollments`, `GET /enrollments/{id}` | 1 | 1.7 |
| `POST /enrollments/{id}/nodes/{nodeKey}/start` | 1 | 1.8 |
| `POST /enrollments/{id}/nodes/{nodeKey}/complete` | 1 | 1.8 |
| `POST /enrollments/{id}/nodes/{nodeKey}/reopen` | 1 | 1.8 |
| `PUT /enrollments/{id}/checklist/{itemId}` | 1 | 1.8 |
| `GET /me/daily`, `GET /enrollments/{id}/daily` | 1 | 1.10 |
| `POST /roadmaps/generate` | 2 | 2.6 |
| `GET /jobs/{id}`, `GET /jobs/{id}/events` | 2 | 2.1 |
| `POST /jobs/{id}/accept` | 2 | 2.6 |
| `POST /pauses`, `DELETE /pauses/{id}` | 2 | 2.9 |
| `GET /notifications`, `POST /notifications/read` | 2 | 2.10 |
| `GET`, `PUT /notification-preferences` | 2 | 2.10, 3.6 |
| `POST /enrollments/{id}/recalculate` | 3 | 3.1 |
| `POST /enrollments/{id}/recalculate/{jobId}/accept`, `/reject` | 3 | 3.3 |
| `POST /enrollments/{id}/migrations` | 3 | 3.4 |
| `POST /enrollments/{id}/migrations/{proposalId}/accept` | 3 | 3.4 |
| `POST /enrollments/{id}/rollback` | 3 | 3.5 |
| `POST /push-subscriptions`, `DELETE /push-subscriptions/{id}` | 3 | 3.7 |
| `GET /discover` | 4 | 4.2 |
| `POST /roadmaps/{id}/fork` | 4 | 4.3 |
| `GET /u/{username}` | 4 | 4.4 |
| `POST /me/policy-acceptances` | 2 | 2.2.8 |
| `PUT /me/cache-sharing` | 2 | Opt in or out (2.2.6, 2.2.9) |
| `GET /me/ai-keys`, `PUT`, `DELETE /me/ai-keys/{provider}` | 2 | Manage own keys (C25) |
| `GET /ai-models` | 2 | Supported models for each key source (C25) |
| `POST /roadmaps/{id}/cache-report` | 2 | 2.2.11 |
| `POST /reports` | 4 | 4.5 |
| `GET /roadmaps/{id}/export` | 4 | 4.6 |
| `GET /badge/{enrollmentToken}.svg` | 4 | 4.6 |
| `GET /me/islands`, `GET /islands/{id}`, `GET /islands/{id}/list` | 2 | 2.9c (C29) |
| `PUT /trees/{id}/spot` | 2 | 2.9d (C30) |

### Added endpoints

The project plan requires these behaviors but lists no endpoint for them. These additions close that gap.

| Endpoint | Phase | Why |
| --- | --- | --- |
| `GET /catalog` | 1 | List curated templates (C9) |
| `POST /enrollments/{id}/nodes/{nodeKey}/abandon` | 1 | IN\_PROGRESS to AVAILABLE (C5) |
| `PATCH /enrollments/{id}` | 1 | Change target date or pace, or abandon the enrollment (C5) |
| `POST /jobs/{id}/reject` | 2 | Reject a generation preview (C16) |
| `POST /roadmaps/{id}/nodes/{nodeKey}/expand` | 2 | AI node expansion (C16) |
| `POST /enrollments/{id}/rollback/preview` | 3 | Show archived progress first (C21) |
| `POST /email/unsubscribe` | 3 | One-click unsubscribe (C22) |
| `POST /auth/email/verify` | 3 | Verify before email is enabled (C24) |
| `POST /auth/password/reset-request`, `/auth/password/reset` | 4 | Account recovery (C24) |
| `POST /roadmaps/{id}/share-token/rotate` | 4 | Rotate a share link (C23) |
| `POST`, `DELETE /enrollments/{id}/badge-token` | 4 | Enable or revoke a badge (C23) |
| `GET /admin/reports`, `POST /admin/reports/{id}/resolve` | 4 | Moderation queue (C23) |
| `GET /me/export`, `DELETE /me` | 4 | Data export and deletion (C23) |

## Release acceptance tests

Tests 1 to 5 are the five in §16; test 6 covers the addendum. Each runs first at the gate shown, then all together on the release candidate.

### Test 1: One template, two learners (Gate 1)

1. Add a common-goal template to the catalog.
2. Start two learners on the same version, with different budgets, timelines, resource constraints and placement results.
3. Pass when both have identical required outcomes, each has a feasible personal queue, and zero model calls were made.

### Test 2: Shared cache and safety (Gate 2)

1. As a user who opts in, generate a validated plan, repeat the request, and confirm a cache hit.
2. Send the same request as another user. Confirm a hit that gives a private copy with nothing of the first user’s but the topic.
3. Change a content constraint, then the safety-policy version, and confirm a miss each time. Confirm that a request with free-text constraints, and one without opt-in, is never reused. Opt out, and separately report an entry, and confirm a miss each time.
4. Submit a goal that yields an unsafe draft. Pass when it never reaches the preview or cache.

### Test 3: Stale preview and rollback (Gate 3)

1. Open a migration preview, then complete a node.
2. Accept the old preview, and confirm a 409 with no changes.
3. Refresh the preview, accept it, do more work, then roll back.
4. Pass when checklist history follows its stable keys and each qualifying event has exactly one XP award.

### Test 4: Midnight and streak rebuild (Gate 2)

1. Complete tasks in two enrollments, on both sides of local midnight.
2. Replay the rollover job for dates already processed.
3. Rebuild the streak from recorded activity and day outcomes.
4. Repeat with a pause, a freeze and both daylight-saving changes. Pass when streaks and freeze balances match every time.

### Test 5: Scale, access and recovery (Gate 4)

1. Work through a graph of 200 nodes and 1,000 edges by keyboard and in list mode.
2. Measure API latency and rendering against the §13 targets.
3. Restore a staging backup, and verify the data.
4. Rotate a share token and unpublish a roadmap, and confirm access ends.
5. Confirm private versions stay isolated. Delete an account, and check every store.

### Test 6: Islands and trees (Gate 2; step 5 at Gate 3)

1. Generate the same island twice, then grow it. Nothing moves and no tree is in water.
2. Finish two tasks at once and plant one sapling twice. Each task counts once and there is one tree.
3. Finish one run on its last day and miss another, across timezones, daylight saving and a pause. Run the job late and twice.
4. Reopen a task, then set a new date on the missed run. The bloom stays, the dead tree stays, and a new sapling appears.
5. Re-plan, migrate and roll back. No tree or island shrinks.
6. As another user, try every island and tree endpoint. Each answers as for a missing item.

Test 5 steps 1 and 2 run at 4.13.

## Risks and success metrics

Every risk in §15 has tasks that reduce it, and every metric in §1 has a place where it is measured.

| Risk | Mitigation in this plan |
| --- | --- |
| The LLM produces unrealistic or unsafe plans | 2.4.3, 2.4.6, 2.5, and user review before saving in 2.6 |
| LLM cost grows | 2.3 allowances and caps, 2.2 cache, 1.5 curated templates |
| Streaks feel punishing | 2.8.8 freezes, 2.9 Rest Mode, 2.11.5 wording; review user feedback after release |
| Users game XP or streaks | 1.9.2 one award per node, 2.8.3 five-minute threshold; periodic review of trivial-task patterns |
| Public content is abused | 4.5 moderation, 4.8.2 rate limits |
| Large graphs hurt usability | 1.3.4 limits, 1.11.7 list mode |
| A dying tree feels punishing | Supportive wording, Rest Mode, movable dates, a new sapling, no notification: 2.9e, 4.12.9 |
| A generator change alters existing islands | Stored generator version and stored examples: 2.9b |
| Large islands are slow to read | Limits and the read test: 2.9c.5 |
| Models arrive late and hold the launch | The backend continues; launch waits at 4.13 |
| Runs started and abandoned to grow an island | Tree limit for new runs: 2.9c, 2.9d |

| Success metric, first 90 days | Target | Measured from |
| --- | --- | --- |
| Goal to first completed node | ≥ 50% of generated roadmaps | 2.6.5 |
| Day-7 retention with reminders on | ≥ 30% | 3.9.6 |
| Valid AI plan within the retry budget | ≥ 95% | 2.12.1 |
| Median daily-view load time | < 500 ms | 1.1.6 |

## Coverage check

Every section of the project plan maps to at least one work package or section here.

| Project plan section | Covered by |
| --- | --- |
| §1 Vision, goals, non-goals, metrics | How to use this plan, all gates, Success metrics |
| §2 Glossary | Build conventions, 1.4, 1.7, 4.3 |
| §3 Tech stack | Build conventions, 1.1, 1.2, 1.3, 1.11, 2.1, 2.4, 3.7, 3.8 |
| §4.1 Selection and personalization | 1.5, 1.7, 2.2 |
| §4.2 Re-planning | 3.1 to 3.3 |
| §4.3 Dual-view frontend | 1.11, 4.12 |
| §4.3.1 Sharing, visibility, forking | 1.4, 1.7, 3.4, 4.1, 4.3 |
| §4.4 Custom builder | 1.6, 2.7 |
| §4.5 Dashboard and profiles | 1.11, 2.11, 4.4, 4.12 |
| §4.6 Rest Mode | 2.9 |
| §4.7 Export, embeds, themes | 4.6, 4.12 |
| §5 Data model | Data model by phase |
| §6.1 Validation gates | 1.3, 3.1.7 |
| §6.2 Node lifecycle | 1.3.8, 1.7, 1.8 |
| §6.3 Daily ranking | 1.10 |
| §6.4 Concurrency and reopening | 1.8 |
| §7 AI pipeline | 2.1 to 2.6 |
| §8 Adaptive re-planning | 1.8.7, 1.9.3, 3.1 to 3.5 |
| §9.1 XP | 1.4.6, 1.9 |
| §9.2 Streaks | 2.8 |
| §9.3 Reminders | 3.6 to 3.8 |
| §9.4 Notification center | 2.10, 4.3.4 |
| §10 Security, privacy, safety | Build conventions, 1.2, 2.5, 4.1, 4.5, 4.7, 4.8 |
| §11 API contract | API by phase |
| §12 Frontend architecture | 1.6, 1.11, 4.6.5, 4.12 |
| §13 Performance, testing, operations | 1.1, 1.12, 2.12, 3.9, 4.9, 4.12 |
| §14 Build phases | Phases 1 to 4 and their gates, 4.13 |
| §15 Risks | Risks and success metrics, 4.12 |
| §16 Release requirements | 4.7, 4.10, Release acceptance tests, 4.13, test 6 |
| [Addendum](project-plan-addendum.md) | 2.9b to 2.9e, 2.11.8, 2.11.9, 3.3.6, 3.4.5, 3.5.6, 4.7.9, 4.7.10, 4.12, 4.13 |
