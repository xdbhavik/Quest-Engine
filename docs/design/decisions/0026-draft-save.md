# 0026. A draft save makes a new immutable version

## Context

A roadmap's graph is edited as a whole, several requests can arrive at once, and learners will later pin a version.

## Decision

- Creating a roadmap makes no version. The first valid draft is version 1.
- `PUT /api/roadmaps/{id}/draft` runs in one transaction: lock the roadmap row, check the owner, compare
  `baseVersionId` with the latest, validate, insert the version with its parent, advance `latest_version_id`. A stale
  base gets 409 with the latest ID and number.
- A save checks the node and edge limits first, then keys, then the whole graph.
- Versions are never updated. Nodes and edges are inserted in JDBC batches.
- The server makes node and checklist keys. A new node sends `new:<label>`, edges use the same string, and the answer
  maps it to the key. An existing key is accepted only if the base version has it (a checklist key only on the same
  node). A repeated label is reported as `DUPLICATE_NODE_KEY`.
- XP is `clamp(round(minutes / 5), 5, 100)`. A client's `xpValue` is accepted and discarded, the one exception to
  [strict input](0020-strict-input.md).
- Lock order for later code: user, roadmap, enrollment.

## Consequences

- Every save stores a full copy of the graph, and there is no save rate limit, so storage only grows.
- `prerequisiteMode` is checked but not stored or returned. Nodes are returned ordered by key.

**Differs from the project plan:** §11 calls the draft `PUT` idempotent; a replay gets 409 and changes nothing.

## Source

Project plan §2, §5, §9.1, §11; implementation plan 1.4.3, 1.4.5, 1.4.6, C10, C11.
