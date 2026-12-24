# 0007. Containers, with nginx serving the app and proxying the API

## Context

The stack must start with one command and deploy by rolling update.

## Decision

Three containers: PostgreSQL, backend and nginx. nginx serves the React build and forwards `/api`, so the browser sees one origin. Local ports bind to 127.0.0.1.

## Alternatives considered

Serving the frontend from Spring Boot: couples the two releases.
Separate origins: needs CORS and weakens the cookie setup.

## Consequences

No hosting is chosen yet. See `runbooks/deploy.md`.

## Source

project plan §13; implementation plan, task 1.1.3.
