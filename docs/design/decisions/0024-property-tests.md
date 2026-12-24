# 0024. Property tests with our own seeded generator

## Context

Task 1.3.9 needs property-based tests, and neither plan names a library.

## Decision

A generator on `SplittableRandom` with a fresh seed per run, printed on failure and replayable with `-Dgraph.seed=`. Test-only JUnit, AssertJ and a pinned Surefire in `graph-core`. Approved by the user.

## Alternatives considered

jqwik: adds shrinking, but it is one more dependency; the user approved going without it.

## Consequences

No automatic shrinking; graphs grow with the case number so early failures are small. §13 also lists ranking among graph-core tests; score tests belong to 1.10.

## Source

project plan §13; implementation plan 1.3.9.
