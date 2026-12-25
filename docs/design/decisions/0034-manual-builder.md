# 0034. The builder edits a whole draft in the browser, with forms as the main route

## Context

The draft API takes a whole graph (0026). The editor must work without dragging, and the skill tree and app shell are
not built until 1.11.

## Decision

- One reducer holds the draft. Forms and pointer actions both go through it. New nodes are `new:<n>`.
- Every action has a form: fields, goal, prerequisites, checklist, resources and reordering. The pointer only adds two
  shortcuts: dragging a node's handle onto another node links them, and a selected link can be removed.
- The diagram is SVG with columns by prerequisite depth, which tolerates cycles. Nodes are not moved by hand, and a
  stored position is sent back unchanged.
- `gates.ts` repeats the server's graph gates for instant feedback and never disables Save. Java and Vitest run the same
  `graph-cases.json`.
- `GET /api/roadmaps?page=N` lists your own roadmaps, 50 a page (a placeholder), and `GET /api/roadmaps/{id}` says
  whether it is `editable`.
- Sign-in, registration, "My roadmaps" and the roadmap page are plain, on two real URLs. 1.11 replaces them.

## Consequences

A change to the server's gates must be made in `gates.ts` too. There is no rename or delete screen yet.

**Differs from the project plan:** §12 lays the tree out with ELK or Dagre; 1.11.3 does that. Neither plan's API table
has the list endpoint or `editable`.

## Source

Project plan §4.4, §6.1, §12; implementation plan 1.6.1 to 1.6.4 and 1.6.6.
