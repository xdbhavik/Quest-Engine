# 0022. Cycle reporting and goal hygiene

## Context

Kahn's algorithm finds that a cycle exists, but its leftovers include nodes that are only downstream of one.

## Decision

After Kahn, an iterative strongly-connected-components pass reports only the nodes on cycles, one failure per cycle group. Self-edges are `SELF_EDGE`. Every node must be, or lead to, a **terminal** required goal. Duplicate edges and duplicate node keys are both refused.

## Alternatives considered

Reporting Kahn's leftovers: highlights innocent nodes.
Accepting any required goal (implementation plan 1.3.3): reports different nodes.

## Consequences

**Differs from the implementation plan:** 1.3.3 says every node is a goal or leads to one; this follows the stricter wording of the project plan §6.1. It also rejects duplicate node keys, which the task text does not list. Gate 5 is left to 3.1.7. "Orphans" (§12) is taken to mean nodes with no path to a goal.

## Source

project plan §6.1; implementation plan 1.3.2, 1.3.3.
