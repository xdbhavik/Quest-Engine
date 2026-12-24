# 0010. Server sessions in PostgreSQL with Spring Session

## Context

Logout must revoke a session, and sessions must survive a rolling deploy. The project plan rules out JWT.

## Decision

`spring-session-jdbc` (approved; neither plan names it). A session holds only the user ID, role and sign-in time, in Spring and JDK types. Anonymous requests create none.

## Alternatives considered

A hand-written session store: more security code to get wrong.
Redis: another service to run.

## Consequences

Each authenticated request reads the database. Expired rows are removed by the library on every instance, without ShedLock; repeats are harmless.

**Differs from the project plan:** §5 says every table has `id`, `created_at` and `updated_at` "unless noted". The two library tables do not.

## Source

project plan §3; implementation plan, tasks 1.2.4 and "Data model by phase".
