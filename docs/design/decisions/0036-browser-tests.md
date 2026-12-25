# 0036. Browser tests run against the whole stack

## Context

Dragging, the leave warning, the keyboard route and two tabs cannot be shown in jsdom.

## Decision

- Playwright (`@playwright/test`, development only) drives Chromium against the running stack, through nginx.
- `scripts/ci/check-builder.sh` chooses the account, runs the tests and removes the rows they created. CI runs it before
  `check-auth.sh`, which fills a rate limit.
- Component tests with Vitest still cover each action and failure.

## Consequences

CI downloads Chromium. The tests use the built frontend, so rebuild the stack before running them locally.

## Source

Project plan §13; implementation plan 1.12.1.
