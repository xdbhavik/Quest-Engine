# 0021. The graph core takes plain records and returns all failures

## Context

The editor must highlight every problem, and the core must not depend on a framework or on configuration.

## Decision

Immutable records for nodes, edges, graphs and limits. Limits are passed in. `GraphValidator` returns either the layers or every failure, each with a `code`, `nodeKeys` and a fixed message, in a stable order. Results do not depend on input order.

## Alternatives considered

Throwing on the first problem: the user would fix one at a time.

## Consequences

Invalid graphs can be represented. Null keys and negative minutes are treated as caller bugs and throw. Nothing calls the validator until task 1.4.5. When it does, 1.4.5 should set an explicit request body limit: an over-limit graph still runs every gate and yields one failure per bad edge. Sets keyed by edges are ordered ones, so crafted keys cannot make checking quadratic.

**Prerequisite modes:** the data model (§5.1) has no mode field. The mode exists only on the input record, must be exactly `ALL` or absent, and is never stored.

## Source

project plan §3, §6.1, §6.2; implementation plan 1.3.1, 1.3.6, 1.3.7.
