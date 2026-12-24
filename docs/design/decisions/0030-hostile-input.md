# 0030. Invalid input must be cheap to refuse

## Context

Review of 1.4 found that sign-in input could cost seconds of CPU before the rate limit: lowercasing is quadratic for
many capital sigmas, `@Email` failed with a 500 on long marks, and Spring lowercases every exception message, which can
quote the request.

## Decision

- Email and username are lowercased only when all ASCII. Their patterns refuse anything else.
- `AsciiEmail` refuses long or non-ASCII text before calling Hibernate's `EmailValidator`.
- `ExceptionResolverConfig` runs Spring's client-disconnect check only for `IOException`.

## Consequences

- `AsciiEmail` uses a Hibernate internal class, and the resolver config depends on how Spring 6.2 resolves exceptions.
  Check both on upgrades; the timing tests in `AuthIT` catch a regression.
- Characters that only lowercase to ASCII, such as the Kelvin sign, are now refused.

## Source

Project plan §10; implementation plan 1.2.2.
