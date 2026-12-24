# 0013. The proxy, not the client, states the client address

## Context

Rate limits are only as good as the address they count.

## Decision

nginx overwrites `X-Forwarded-For`. It believes an outer proxy only within `TRUSTED_PROXY_CIDR`, which by default trusts none. The backend accepts the header from private addresses. IPv6 is grouped by /64.

## Alternatives considered

Appending to the header: a client could choose its own address.

## Consequences

The backend port must stay private. A CDN in front of a load balancer would need more configuration.

## Source

project plan §10; implementation plan, task 1.2.6.
