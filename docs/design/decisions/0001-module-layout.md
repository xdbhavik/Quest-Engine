# 0001. Plain Java graph core beside the Spring app

## Context

Graph logic has to be testable on its own and free of framework code.

## Decision

Two Maven modules: `backend/graph-core` (plain Java) and `backend/app` (Spring Boot), with one package per feature module plus `shared`. The Maven enforcer fails the build if Spring, JPA or Hibernate reaches `graph-core`, and a script proves the rule works.

## Alternatives considered

- One module with a package convention: nothing would stop a framework import.
- One Maven module per feature: more build upkeep than a small project needs.

## Consequences

`shared` is an extra package the plans do not list, for code no feature owns.

## Source

project plan §3; implementation plan, "Backend modules" and task 1.1.1.
