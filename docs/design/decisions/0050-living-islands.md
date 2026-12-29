# 0050: Living islands and sakura trees

Accepted 2026-12-29 (a design; nothing is built). Settles C26 to C37 of the
[implementation plan](../../implementation-plan.md). The requirement is the
[addendum](../../project-plan-addendum.md). Numbers marked (P) are placeholders. 0049 is kept for package 2.4b.

## Context

The user approved islands that grow with completed work and a sakura tree for each roadmap run, with the 3D frontend
waiting for their models. The server must decide everything, the same input must always give the same island, and growing
must never move what is there.

## Modules

`backend/island-core` is plain Java with the same ban on Spring and JPA as `graph-core`. The app package `islands` owns
the tables and endpoints, and a `Growth` component that `progress` calls inside its transaction, as it calls `XpLedger`.
`islands` never calls `progress`.

## Generation

- **Land** is square cells of 1 m with integer coordinates. Randomness is a 64-bit integer hash of seed, generator
  version, purpose and cell. No floating point, `Math` or `java.util.Random`, so every platform agrees.
- **A fixed sequence of cells.** Start at (0,0); add the neighbouring cell with the lowest key (squared distance × (100 +
  smooth noise from 0 to 40), ties by x then z). Size `n` is the first `120 + 60n` cells (P). A smaller island is always
  the start of a larger one, so land stays connected and nothing moves. This makes "only adds" true by construction.
- **Scatter** (grass, bushes, stones) depends only on a cell's own hash, on at most 8% of cells. Some seeds have no
  stones.
- **Trails** exist for some seeds. Each runs outward on a path fixed for the whole plane and is shown up to its first
  water cell, so it only ever extends. A trail cell holds no scatter.
- **Room for trees.** Trees stand at least 4 cells apart, so one blocks at most 45 cells. Keeping land at least 45 ×
  trees + 1 cells leaves a free cell wherever earlier trees stand. Dead and unplanted living trees count.
- The cell formula and tree spacing are code constants tied to the generator version: a setting could alter islands that
  already exist. Old generator versions stay in the code.
- **Ocean:** islands sit on a spiral, 400 m apart, stored at creation; even the largest do not touch.
- Ground is flat. Layouts are worked out on read and not stored; add a cache only if the speed test fails.

## Growth

- `growth_events`, unique on enrollment and node key, records the minutes at a node's **first** completion. It survives
  reopening and archiving, so nothing counts twice and nothing is taken back.
- Island size = the largest of the stored size, the completed minutes in steps (at most a configured cap) and the size
  the trees need.
- With E the minutes in the run's events and R the minutes of pinned nodes that are neither credited nor in an event, the
  percentage is the larger of the stored value and `floor(100 × E / (E + R))`: at most 99 before blooming, 100 when
  bloomed, 0 if E + R is 0. If a re-plan adds work, it holds until the work catches up.

| Percentage or state | Stage |
| --- | --- |
| 0 to 24 | SAPLING |
| 25 to 49 | YOUNG |
| 50 to 74 | GROWING |
| 75 to 99 | BUDDING |
| Bloomed | BLOOMED |
| Dead | DEAD, percentage frozen |

## Tree states

| From | Event | To |
| --- | --- | --- |
| none | A run starts | LIVING, unplanted |
| LIVING | The run becomes COMPLETED and E > 0 | BLOOMED: final, can still be planted |
| LIVING | Deadline passed, or run abandoned | DEAD: final, cannot be planted |
| DEAD, run still ACTIVE | A new target date is set | A new LIVING sapling at the run's percentage |

## Deadlines

One pure function takes the target date, the pauses and the user's local date. The tree is dead when the local date is
after the effective target; comparing dates, not hours, covers daylight saving. A pause that starts on or before the
effective target freezes it and then moves it by the pause's actual length, once. A run with no uncredited work has no
deadline, since it could never bloom.

The deadline is settled first, under the locks, by completion, enrollment changes, planting, timezone changes and pause
start and end; reads apply the same function without writing. So it does not matter when the rollover job runs: finishing
late never blooms, and moving a date after it passed gives a new sapling rather than rescuing the tree.

## Completion transaction

Lock order: user, roadmap, enrollment, island, tree. After the replay check, settle the deadline. After the run's status
is known: insert the growth event; if new, add its minutes to the island and recompute the size by arithmetic; update the
percentage; bloom if COMPLETED. No layout is generated.

## Tables

| Table | Holds |
| --- | --- |
| `islands` | Owner, order, skill name and key (null for the unused starter), seed, generator version, size, completed minutes, ocean position. One skill is one island |
| `trees` | Owner, enrollment, island, sequence, state, percentage, cell (both or neither), planted and ended dates, end reason. One LIVING or BLOOMED per enrollment; one per cell |
| `growth_events` | Owner, enrollment, node key, minutes; unique enrollment and node key |
| `enrollments` | Adds `island_id` |

Migrations take the next free numbers when built. They give every account but SYSTEM a starter island and every run not
abandoned a tree; nothing is deployed, so this affects local data only.

## API

`GET /me/islands`, `GET /islands/{id}`, `GET /islands/{id}/list`, `PUT /trees/{id}/spot`; enrolling and accepting a
preview take exactly one of `islandId` or `newSkillName`; `GET /catalog` adds `suggestedSkill` and
`GET /enrollments/{id}` the island and tree. Positions are whole centimetres, rotation whole degrees about the vertical
axis, scale whole percent.

## Settings (`quest-engine.islands`, all P)

`minutes-per-step` 120, `max-work-size` 300, `max-islands` 50, `max-trees-for-new-runs` 500, `max-trees` 1000.

## Consequences

"Always room" needs a tree limit. Placement lowers the work a tree needs but never grows it. A dying tree pulls against
the project plan's aim of not punishing (§1, §15): wording stays supportive, Rest Mode and new dates exist, and no
notification is sent for a death. The island drawing target and the 3D library are chosen in 4.12.
