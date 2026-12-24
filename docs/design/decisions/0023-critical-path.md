# 0023. Critical path in minutes, with weights per enrollment

## Context

Daily ranking uses the longest remaining path through a node, normalized to 0–1, without saying what is measured.

## Decision

Path length is estimated minutes of work. A node's weight is the longest path through it divided by the longest path in its graph, using remaining minutes; a total of zero gives zero. Ties break by stable key. Level is the longest edge count from a root, and a parallel group is every node on one level. Approved by the user.

## Alternatives considered

Node count: five 5-minute nodes would outrank one 3-hour node.
Scaling across all enrollments: the longest roadmap would always win.
Parallel groups as separate branches.

## Consequences

Task 1.10 passes remaining minutes, with zero for finished nodes. §6.3's "remaining minutes" could also mean the remaining budget; here it means work. The 1.3 prompt cites C13 for this weight, but C13 covers only deadline urgency.

## Source

project plan §6.1, §6.3; implementation plan 1.3.5, 1.10.
