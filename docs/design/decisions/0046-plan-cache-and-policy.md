# 0046. How the shared cache is built

Adds to [0031](0031-shared-generation-cache.md), which says what is shared and why.

## Decision

- A goal is matched to a curated roadmap by exact normalised name or alias. Otherwise a shared plan is served only by an
  exact key: topic, starting level, language, cost and the model, generator, validation and safety versions.
- Only a screened request (topic and structured constraints) can reach lookup or store. Screening fails closed, and
  English only.
- A hit writes a private copy with new node and checklist keys, so copies cannot be linked.
- A plan is stored after its job is saved, in a separate transaction, so a cache failure never loses a paid plan. The
  user must have accepted the current policy and opted in before the job was created.
- The policy is accepted when an account is created (user's decision, 2026-12-29), and again when it changes. Until a
  person has written and approved one, registration asks nothing and sharing is off. Accepting is not opting in.
- Opting out deletes the user's active entries. A reported or withdrawn entry stays until it expires as a marker with no
  plan and no user, so it cannot be shared again.
- An operator restores or withdraws reported plans with the SQL in the [runbook](../../runbooks/plan-cache.md).
- The cache is off unless `quest-engine.plan-cache.enabled` is set.

## What later packages must do

- **2.4:** build the shared request from the stored job input, never from raw goal or free text, and test it. The
  generator gets the normalised topic. Publish the generated plan inside the result save.
- **2.5:** issue the safety approval only after positively classifying topic and plan as not health-adjacent. Word lists
  alone miss things.
- **2.6:** call the cache before creating a job or reserving allowance, and recognise a repeated request.
- **2.11.6:** show the exact topic before sharing; it becomes visible to others. Add the opt-in, report and
  re-acceptance screens.
- **4.7.4:** account deletion calls the cache removal in its transaction.

## Consequences

Screening cannot spot names and refuses some harmless topics. A database operator could link a contribution to a user by
time; users cannot. Nothing alerts operators to a report beyond a log warning. Once a policy is approved, the CI scripts
and browser tests that register accounts must accept it.

## Source

Project plan §4.1, §5.3, §7; implementation plan 2.2; records 0031 and 0032.
