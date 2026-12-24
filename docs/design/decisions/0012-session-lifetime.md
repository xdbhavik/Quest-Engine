# 0012. Sessions end after 7 idle days or 30 days in total

## Context

Neither plan gives lifetimes. The review found that a stolen cookie kept in use never expired.

## Decision

7 days idle. A session also ends 30 days after sign-in however much it is used; the server deletes it and answers 401. The 30 days comes from the cookie's max-age, so one setting controls both. A value of zero or less stops startup.

## Alternatives considered

Cookie max-age only: the browser enforces it, a thief need not.

## Consequences

Users sign in at least every 30 days. Both values are placeholders.

## Source

implementation plan, task 1.2.3. Decided 2026-12-24 on the user's instruction to choose what should be done.
