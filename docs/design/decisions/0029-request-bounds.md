# 0029. Requests are bounded before they are parsed

## Context

A graph needs a large body, and review showed that one request could exhaust memory or hold a thread for minutes.

## Decision

- A JSON draft `PUT` may be 4 MiB; every other request 64 KiB. nginx and `BodySizeFilter` both enforce this and answer
  413 in the error envelope. The filter counts chunked bytes as they are read.
- Nodes, edges, checklist items and resources are cut off at one past their limit while the body is read, so Bean
  Validation never sees a huge list.
- Spring's form filter and multipart are off, and Tomcat's form limit is 64 KiB: nothing accepts forms.
- Numbers are refused for enum fields.

## Consequences

- A chunked over-limit request that nothing reads gets 404 or 415 instead of 413; nginx still refuses it.
- Known and accepted for now: many descriptions just under the normalizing threshold can cost a few seconds of CPU in
  one request, and there is no save rate limit.

The limits are placeholders. See also [0025](0025-over-limit-failures.md).

## Source

Project plan §10; implementation plan 1.4.5.
