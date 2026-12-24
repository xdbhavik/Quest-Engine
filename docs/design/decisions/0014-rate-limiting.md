# 0014. Fixed-window rate limits counted in PostgreSQL

## Context

Limits must hold across instances without adding a service.

## Decision

One atomic upsert per check on the database clock, committed in its own transaction. Refusals are 429 with `retryAfterSeconds`. Expired rows are cleared every 100th check, in a separate transaction that skips locked rows.

## Alternatives considered

Redis or Bucket4j: new dependencies.
In-memory counters: each instance would count alone.

## Consequences

Up to twice the limit can pass across a window boundary. A check inside a transaction needs a second pool connection. Requests refused for CSRF or an invalid body are not counted.

## Source

project plan §10; implementation plan, task 1.2.6.
