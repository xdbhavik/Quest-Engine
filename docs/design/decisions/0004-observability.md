# 0004. JSON logs, request IDs and metrics on a private port

## Context

Operators need to trace one request and see latency per endpoint.

## Decision

Structured ECS JSON logs. Each request has an ID, logged and returned as `X-Request-Id`. The request log records the route pattern, not the raw path. Prometheus histograms (`micrometer-registry-prometheus`, approved by the user) on port 9090 with health.

## Alternatives considered

In-process percentiles: cannot be combined across instances.

## Consequences

Port 9090 has no login and must never be public. Startup log lines have no request ID.

## Source

project plan §13; implementation plan, task 1.1.6.
