# 0020. Strict JSON input

## Context

A request that is quietly reinterpreted looks like it worked.

## Decision

Unknown fields, decimals for whole numbers, strings (including blank ones) for numbers, and numbers or booleans for text are refused with 400. An explicit `null` in `PATCH /me` means no change.

## Alternatives considered

Jackson's defaults, which coerce values.

## Consequences

Applies to every request body.

## Source

implementation plan, task 1.2.5.
