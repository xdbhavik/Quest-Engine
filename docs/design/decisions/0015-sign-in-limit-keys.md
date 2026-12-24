# 0015. Sign-in limits per address, per email and address, and per email

## Context

Counting 5 a minute by email alone let anyone block a known user's sign-in.

## Decision

Login and register count, in order: the address (10 a minute), email with address (5 a minute), then email from anywhere (50 a minute, `auth-per-email`). A refused request is not counted further on.

## Alternatives considered

Email alone at 5: trivial lockout.
Email with address only: no per-user limit, so guessing from many addresses would be unbounded and §10 would not be met.

## Consequences

One address cannot use up more than 5 of the 50, so locking a user out takes about ten addresses. With IPv6 a single customer can hold that many /64 blocks, so the protection is weaker there. A wider block limit was not added. 50 is a placeholder.

## Source

project plan §10 (per-IP and per-user). Decided 2026-12-24.
