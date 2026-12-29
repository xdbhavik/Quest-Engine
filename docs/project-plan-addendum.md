# Project plan addendum: living islands and sakura trees

Approved by the user on 2026-12-29. This file wins over [project-plan.pdf](project-plan.pdf) **only** for this feature
and for when the frontend is built. The PDF is not edited. The feature adds to the skill tree and daily queue; it does
not replace them.

## What is wanted

1. Every user has their own procedurally generated island in an ocean, with some grass and bushes, and sometimes stones
   and trails.
2. The island grows as the user completes tasks in their roadmaps.
3. A user can have several islands, one per skill.
4. A new roadmap gives the user a tree sapling to plant anywhere on the island.
5. The tree grows as that roadmap progresses, and blooms into a sakura tree when the roadmap is complete.
6. If the roadmap is not complete by its target date, the tree dies.
7. The user will send Blender models and design details later. The real frontend starts only then. Until that point the
   work is the backend and a plain test frontend.

## Rules

### Islands

- A new account gets one small starter island. The first skill uses it, and each new skill adds another island in the
  same ocean.
- When starting a roadmap, the user picks one of their skills or names a new one. Catalog roadmaps suggest a skill. No
  AI call is used for this.
- An island grows with the completed work of all its roadmaps. It never shrinks, and there is always room for the next
  tree. The limits are kept in configuration.
- The server generates islands in a plain Java module, like `graph-core`. Each island has its own random seed. The same
  seed, generator version and size always give the same island.
- Growing only adds. Existing land, stones, trails and trees never move.
- The API returns data, not 3D files: the land shape, plus an asset key, position, rotation and scale for each object.
  The models must plug in later with no backend change.

### Trees

- Progress belongs to a roadmap run (enrollment), so the sapling is given when a run starts, not when a draft is saved.
- Each run has one living tree, planted once on that skill's island. The server checks that the spot is on land and
  clear of other trees. A tree planted late appears at the size already earned.
- Growth follows the run's completed work, measured in estimated minutes. The API returns the percentage and a stage
  from a small fixed set. Placement credit does not count and cannot bloom a tree by itself.
- The tree blooms when the run becomes COMPLETED, and stays bloomed even if a task is reopened.
- Growth never goes backwards, even after a reopen, re-plan, migration or rollback.
- The tree dies if the target date ends in the user's timezone before the run is COMPLETED, or if the user abandons the
  run. With no target date it has no deadline. Rest Mode freezes the deadline. An unplanted sapling follows the same
  rules.
- The date decides, not when the job runs. Finishing on the last day always blooms, even if the job is late or runs
  twice.
- Only the tree dies. Finished work, XP, streaks, badges and island size stay, and the user can carry on. Setting a new
  target date gives a new sapling. The dead tree stays on the island.

### Backend

- Growth is updated inside the existing completion transaction, with the same lock order. An island layout is never
  generated inside it.
- Tree deaths reuse the day rollover job and the shared clock.
- The server decides growth, stage and size. The client never sends them.
- The owner is checked on every island and tree endpoint. Islands are private for now.
- Island reads must meet the plan's API speed target.
- Data export and account deletion cover islands and trees.
- Every island also has a plain list version for screen readers.

## Where this is planned

Decisions C26 to C37, packages 2.9b to 2.9e, added tasks in 2.11, 2.13, 3.3 to 3.5, 3.10 and 4.7, and packages 4.12 and
4.13 in [implementation-plan.md](implementation-plan.md). The design is in
[decision 0050](design/decisions/0050-living-islands.md), the models in [assets/asset-list.md](assets/asset-list.md).
