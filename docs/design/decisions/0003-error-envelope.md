# 0003. One error envelope for every API failure

## Context

The editor and the frontend need errors they can act on, and errors must not leak internals.

## Decision

Every `/api` failure returns `{code, message, details}`. One exception handler builds it, including for 401, 403, CSRF and 429, which happen outside Spring MVC and are routed to it. nginx returns the same shape when the backend is down.

## Alternatives considered

Spring's problem details format: a different shape from the one both plans name.

## Consequences

Expected failures throw `ApiException`. Unexpected ones are logged and returned as a generic 500.

## Source

project plan §11; implementation plan, task 1.1.5.
