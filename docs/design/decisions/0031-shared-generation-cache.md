# 0031. Generated roadmaps are cached and shared between users

Status: decided by the user on 2026-12-25; safeguards approved by the user on 2026-12-28. Not built. It belongs to
package 2.2.

## Context

Many people ask for the same skill, and generating the same roadmap for each costs time and money. A cache private to one
user saves almost nothing, because one user rarely repeats a request.

## Decision

A validated generated blueprint may be reused for other users who ask for the same thing. This replaces the private-only
cache rule. Progress is never cached or shared.

## Safeguards

- **Nothing personal goes in.** A shareable plan is generated only from a topic the user confirms (for example "Learn
  Rust") and structured choices. Raw goal text and free-text constraints never reach a shared generation, so there is
  nothing to scrub afterwards and one user's wording cannot steer another's plan.
- **Not shared:** requests with free-text constraints, and health-adjacent ones.
- **Consent:** contributing is opt-in and needs acceptance of the current privacy policy and terms, which describe the
  cache; a changed description must be accepted again. Opting out or deleting the account stops sharing and removes the
  contributor's entries. Copies already made stay; they hold nothing personal.
- **No link back:** an entry identifies nobody. A separate private record links it to the contributor, only so it can be
  withdrawn.
- **Checks, reports and log:** the topic and the plan are screened before sharing; a reported entry stops being served;
  sharing, serving, reports and withdrawals are logged without raw user text; a switch turns the cache off.
- **Safety:** only plans that pass validation and safety review (2.5) are cached, never a user's edited version. An
  operator can withdraw a bad entry.
- **Matching:** exact, on topic, content constraints (starting level, resource language and cost), model, generator,
  validation and safety-policy versions. Daily minutes and target date are adjusted at enrollment.
- **Expiry:** 90 days (placeholder), and at once on a version change.
- **Access:** a hit creates the user's own private roadmap. No user reads another's roadmap.

## Order with ready-made roadmaps

The curated catalog is matched first (0032). The cache never creates a template or an approval. A template added later
takes precedence over cached plans for that goal.

## Differs from the project plan

§4.1 (the user's private cache), §5.3, §7 step 1, §14 Phase 2 and release test 2 still say private. Release test 2 also
expects a miss when constraints change; here a change of time budget or target date is a hit. This record overrides the
project plan, which is not edited. The implementation plan (2.2, 4.7.5, release test 2) was updated to match.
