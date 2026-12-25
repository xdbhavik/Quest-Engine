# Deploy

Nothing is provisioned yet. This describes what the host must provide and how to release, whichever host is chosen.

## Set up once

1. **PostgreSQL.** Create one managed PostgreSQL 17 instance for staging and one for production. Require TLS, block
   public access, and give each its own user that owns the `questengine` database.
2. **Backups.** Turn on daily backups before the first deploy. See [backup-restore.md](backup-restore.md).
3. **Registry.** Create a private container registry for the `backend` and `frontend` images.
4. **Services.** Run both images in each environment, with at least two backend instances in production.
5. **Network.** Publish only the frontend, over HTTPS. Keep backend ports 8080 and 9090 private. Port 9090 serves health
   and metrics without a login.
6. **Secrets.** Put the settings below in the host's secret store, with different values in each environment.

| Service | Variable | Example |
| --- | --- | --- |
| backend | `DATABASE_URL` | `jdbc:postgresql://host:5432/questengine?sslmode=verify-full` |
| backend | `DATABASE_USERNAME`, `DATABASE_PASSWORD` | From the secret store |
| frontend | `BACKEND_ORIGIN` | `http://backend.internal:8080` |
| frontend | `TRUSTED_PROXY_CIDR` | `10.0.0.0/24`, the load balancer's addresses |

Never set `SERVER_SERVLET_SESSION_COOKIE_SECURE` on a deployed environment. Cookies are Secure unless it is `false`.

### Client addresses

Rate limits count by client address, so it has to be right.

- With no proxy in front of the frontend, leave `TRUSTED_PROXY_CIDR` unset.
- With a load balancer in front, set it to that balancer's address range, and nothing wider. nginx then takes the last
  address the balancer added to `X-Forwarded-For`. Left unset, every user shares the balancer's address and one limit.
- With a CDN in front of the load balancer, the last address is the CDN's. The balancer must then replace
  `X-Forwarded-For` with the client address the CDN reports, and accept traffic from the CDN only.
- The backend believes `X-Forwarded-For` from any private address, so keep port 8080 reachable by the frontend only.

After the first deploy, send 11 failed logins within a minute, each with a different email and a made-up
`X-Forwarded-For`. The last must return 429. The same from a second network must still return 401.

`sslmode=verify-full` needs the provider's CA certificate. Follow the provider's instructions for the JDBC driver.

## Health checks

| Purpose | Backend check on port 9090 | When it fails |
| --- | --- | --- |
| Ready | `/actuator/health/readiness`, includes the database | Stop sending traffic |
| Alive | `/actuator/health/liveness`, excludes the database | Restart the instance |

Do not restart on the readiness check: a database outage would restart every instance.

## Release

1. Confirm CI passes on the commit.
2. Build both images once and tag them with the commit SHA. Staging and production run the same images.
3. Deploy to staging, then run the checks below.
4. Confirm that a production backup finished in the last 24 hours. If the release has a migration, take a fresh one.
5. Roll out to production one instance at a time. Start the new instance, wait until it is ready, then stop an old one.
   Allow at least 40 seconds for shutdown, so requests in progress can finish.
6. Run the checks again, then tag the commit, for example `v0.1.0`. From then on, CI also tests upgrading from that tag.

Flyway runs when the backend starts. It takes a database lock, so two instances starting together are safe.

### Before the first release with the catalog

Startup creates the system account `quest-engine` (`system@quest-engine.invalid`) and fails if a user already holds that
username or email. On any database that has accepted registrations, run this first; it must return nothing:

```sql
SELECT id, username, email FROM users WHERE (username = 'quest-engine' OR email = 'system@quest-engine.invalid') AND role <> 'SYSTEM';
```

If it returns a row, tell that user and rename the account, then deploy.

### Checks

- `GET /api/health` on the public address returns `{"status":"UP"}`.
- An unknown path such as `/api/nope` returns 401 with the error envelope and an `X-Request-Id` header, because
  everything under `/api` that is not public needs a login.
- Registering, signing in, `GET /api/me` and signing out work on the public address, and the `SESSION` cookie is marked
  `Secure`, `HttpOnly` and `SameSite=Lax`. Use a test account.
- Logs are JSON, and searching for that request ID finds the request.
- p95 latency and the 5xx rate match the level before the release.

## Make an administrator

No endpoint does this. In the database, run both statements. The second signs the user out, because a session keeps the
role it started with.

```sql
UPDATE users SET role = 'ADMIN', updated_at = now() WHERE username = 'name';
DELETE FROM spring_session WHERE principal_name = (SELECT id::text FROM users WHERE username = 'name');
```

To remove the role, do the same with `'USER'`.

## Migrations during a rolling deploy

Old and new versions run side by side, so each migration must work with both. Split a breaking change over releases:

1. Add the new column or table, and write to both the old and the new.
2. Copy existing data across and read from the new one.
3. Remove the old one in a later release, when no running version uses it.

## Roll back

- **Code only.** Deploy the previous image tag. This is safe when migrations followed the rule above.
- **Bad migration.** Fix it with a new migration. Never edit a released one or change the Flyway history table.
- **Damaged data.** Follow [backup-restore.md](backup-restore.md). Restoring loses everything written since the backup.

## Latency

Prometheus scrapes `/actuator/prometheus` on port 9090. This gives p95 per endpoint across all instances; use `0.50`
for p50:

```
histogram_quantile(0.95, sum by (le, method, uri) (rate(http_server_requests_seconds_bucket{uri=~"/api/.*"}[5m])))
```

The target is p95 under 300 ms, excluding AI jobs (project plan, section 13).
