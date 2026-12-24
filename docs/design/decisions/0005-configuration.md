# 0005. Validated configuration with placeholder values

## Context

Limits must be tunable, and a bad value must not reach production quietly.

## Decision

Settings under `quest-engine` are typed and validated; a bad or missing value stops startup. Graph limits are 200 nodes and 1,000 edges. The daily budget (60 minutes) and all rate limits are placeholders.

## Alternatives considered

Constants in code: not tunable.

## Consequences

The placeholders still need the user's confirmation.

## Source

project plan §6.1; implementation plan, task 1.1.7.
