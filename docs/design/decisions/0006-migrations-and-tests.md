# 0006. Flyway migrations, tested on real PostgreSQL

## Context

Schema changes must work from an empty database and from the last release.

## Decision

Flyway owns the schema and Hibernate only validates it. Integration tests use Testcontainers. CI also upgrades from the newest `v*` tag and skips with a notice until one exists. Released migrations are never edited.

## Alternatives considered

An in-memory database: it behaves differently from PostgreSQL on locking and SQL.

## Consequences

Tests need Docker.

## Source

project plan §13; implementation plan, task 1.1.2.
