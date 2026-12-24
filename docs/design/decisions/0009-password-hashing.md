# 0009. bcrypt through a delegating encoder

## Context

Passwords need an adaptive hash that can be changed later.

## Decision

bcrypt, strength 10, stored with a `{bcrypt}` prefix. Passwords are 12 characters or more and at most 72 UTF-8 bytes, which is all bcrypt reads.

## Alternatives considered

Argon2 or scrypt: Spring's encoders need Bouncy Castle, another dependency.

## Consequences

Long passphrases above 72 bytes are refused rather than silently cut.

## Source

implementation plan, task 1.2.2.
