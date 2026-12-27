# 0044. Every call names the account it is made for

## Context

A second account can sign in in another tab, and the cookie is shared. A page still showing the first account would then
read and change the second one's data.

## Decision

The web app sends `X-Account-Id` with every call except those that say or change who is signed in (`/api/me` reads and
`/api/auth/`). If it differs from the session's account, the server answers `409 ACCOUNT_CHANGED` and does nothing. A
call that names no account follows the usual rules, so the header is a guard and not an access control. A page that has
gone, or belongs to an earlier session, ignores its late answers.

## Consequences

The browser drops what it read and asks who is signed in. Ownership checks (0018) are unchanged.

## Source

Project plan §10, §12.
