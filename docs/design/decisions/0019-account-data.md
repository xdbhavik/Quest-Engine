# 0019. Account identifiers and stored fields

## Context

Usernames and emails must be unique regardless of letter case.

## Decision

Both are trimmed and lowercased before storage, with unique keys and check constraints. `users` holds every column of §5.1 plus the daily budget (C2). Timezones must be names in Java's region list.

## Alternatives considered

Case-insensitive column types: an extension to manage.

## Consequences

Display capitals are not kept. Reserved names such as `admin` wait for task 4.4.4, as the user accepted. Sign-in uses email.

## Source

project plan §5.1; implementation plan, task 1.2.1 and decision C2.
