# 0018. One owner check, with no admin bypass

## Context

Every write must check ownership without revealing which IDs exist.

## Decision

`OwnerCheck` returns the item or the same 404 for missing and foreign items. Admins get no bypass. `/api/admin/**` requires the admin role. No endpoint creates an admin.

## Alternatives considered

Admin access to everything: §10 gives the role for moderation.

## Consequences

Later modules must use `OwnerCheck` for writes and private reads.

## Source

project plan §10; implementation plan, task 1.2.7 and "Access".
