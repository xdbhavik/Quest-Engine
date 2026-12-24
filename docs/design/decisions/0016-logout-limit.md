# 0016. Logout has its own rate limit buckets

## Context

Sharing the sign-in buckets let other people on one address keep a user signed in.

## Decision

Logout is limited per address and per user in separate `logout` buckets, with the same values as sign-in.

## Alternatives considered

No limit on logout: §10 asks for limits on auth endpoints.

## Consequences

Only signed-in logouts can use up these buckets.

## Source

project plan §10. Decided 2026-12-24.
