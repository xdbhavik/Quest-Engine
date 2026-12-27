# 0043. A small router, one query cache, and a graph that is placed in a worker

## Context

The project plan (§12) asks for a query cache, an SVG graph laid out in a worker, a list view and optimistic completion.
Neither plan names a router. The editor (0034, 0035) keeps an unsaved draft that only the browser's own question before
unloading protects, also against Back.

## Decision

- A hand-written router over the History API (`router.tsx`). The editor is entered and left by loading the page, so
  Back and closing the tab both ask before a draft is lost.
- TanStack Query holds what the server answers, keyed by account. It is cleared on sign-out, a 401 and a change of
  account. The editor keeps its own requests.
- Dagre (chosen over ELK for size and licence) places the editor's and the quest's graph in a web worker. An answer for
  an earlier graph is ignored. If there is none, the quest shows its list.
- The list is a full alternative to the graph, and the first view at 48rem or narrower.
- Only completing a step and ticking an item are shown before the server answers, and only the step and what it directly
  unlocks are predicted. One change at a time for each enrollment. A refusal takes the prediction back, and every answer
  is followed by a new read.
- `GET /api/enrollments/{id}` names the critical path (`criticalPath`), so the browser does not work it out again.

## Consequences

Moving to or from the editor costs a page load. XP, pace and status change only when the server has answered. A tick is
drawn a moment after the click.

## Source

Project plan §4.3, §4.5, §12; tasks 1.11.1 to 1.11.10.
