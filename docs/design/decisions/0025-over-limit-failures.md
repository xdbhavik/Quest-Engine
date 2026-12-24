# 0025. An over-limit graph reports only the limit failures

## Context

A saved draft returns every graph failure together. A graph over the node or edge limit can produce one failure per bad
edge, so a crafted request could be answered with a response larger than itself.

## Decision

When a draft is over the node or edge limit, the save returns only the limit failures. Within the limits, every failure
is returned. This applies to the draft endpoint (task 1.4.5, not yet built); `graph-core` still runs every gate.

## Alternatives considered

Returning every failure: an oversized graph must be cut down anyway, running every gate on it is wasted work, and it is a
denial-of-service risk.
Truncating the list: the user could not tell what was left out.

## Consequences

A user with an oversized graph sees other problems only after it is within the limits.

**Differs from the project plan:** §6.1 says failures return structured errors, and task 1.3.7 returns all failures
together. This narrows that for over-limit graphs only. Approved by the user on 2026-12-24.

## Source

Project plan §6.1; implementation plan 1.3.7 and 1.4.5.
