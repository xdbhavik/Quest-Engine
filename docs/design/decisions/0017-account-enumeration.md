# 0017. Sign-in reveals nothing; registration names a taken email

## Context

Responses can reveal which emails have accounts.

## Decision

A wrong password and an unknown email give the same 401 and both run a hash check. Registration returns 409 naming the taken field.

## Alternatives considered

A generic registration answer: not possible without email verification.

## Consequences

Registration reveals that an email is registered until verification arrives (C24, Phase 3). The user accepted this.

## Source

project plan §10; implementation plan, decision C24.
