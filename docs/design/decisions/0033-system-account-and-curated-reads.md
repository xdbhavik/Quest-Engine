# 0033. A system account owns curated roadmaps, which signed-in users may read

## Context

Curated roadmaps need an owner nobody can sign in as, and learners must see one before enrolling.

## Decision

- Startup creates `quest-engine` with role `SYSTEM`. Sign-in treats it as unknown. Startup fails if a user already holds
  its name or email ([runbook](../../runbooks/deploy.md)).
- `GET /api/roadmaps/{id}` also answers any signed-in user when the roadmap has an active catalog entry. This adds an
  exception to [0027](0027-roadmap-access-and-delete.md). Writes stay owner-only, and anonymous reads wait for Phase 4.

## Consequences

A 1.4 instance cannot load the `SYSTEM` role, so during a rolling deploy or rollback a sign-in with the system email
returns 500 there. Accepted.

**Differs from the project plan:** §10 names only the admin role.

## Source

Project plan §10; implementation plan 1.5.5.
