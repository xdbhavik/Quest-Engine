# 0011. Session cookie with CSRF protection

## Context

The web app signs in with a cookie, so state changes need CSRF protection.

## Decision

`SESSION` is HttpOnly, SameSite=Lax and Secure. Only local Docker turns Secure off. The client reads the `XSRF-TOKEN` cookie and returns it as `X-XSRF-TOKEN`. Login and logout replace it.

Two windows of one browser share the cookie, so the web app sends the account it is showing as `X-Account-Id` on every call except those about signing in and `GET /api/me`. A call that names a different account from the session's is refused with 409 `ACCOUNT_CHANGED`, before anything is read or changed.

## Alternatives considered

JWT in browser storage: ruled out by the project plan.

## Consequences

A hostile sibling subdomain could plant the CSRF cookie, so none should host untrusted content.

## Source

project plan §3; implementation plan, task 1.2.3.
