# API rate limiting

The servlet filter runs before authentication on /api/* when `bank.rate-limit.enabled=true`. The production profile enables it. Other profiles can opt in. The default store is local. The separate authentication POST filter and account lockout continue to apply independently.

## Configuration

| Setting | Default | Meaning |
| --- | --- | --- |
| bank.rate-limit.requests-per-minute | 120 | Requests per servlet remote address in a fixed minute |
| bank.rate-limit.max-clients | 10000 | Distinct addresses admitted per minute |
| BANK_API_QUOTA_STORE | local | local for process memory, mysql for a shared MySQL window |
| BANK_API_QUOTA_KEY | unset | Independent base64-encoded 32-byte random secret required by mysql mode |
| BANK_POOL_WARNING_PERCENT | 100 | Admin warning at or above this percentage of active pool connections (1–100). Waiting threads also trigger a warning. |
| BANK_LATENCY_WARNING_MS | 0 | Recent maximum request latency warning in milliseconds. Zero disables the warning. |

Use the same quota settings and secret on every replica. Provision the key through a secret manager. Key changes alter client tags, so coordinate rotation at a minute boundary. Keep the existing local mode until shared storage, network topology and available database capacity have been validated. Mixed local and shared replicas enforce different quotas.

## Behavior and deployment

In MySQL mode, the database clock selects the minute. A short transaction increments the keyed client counter using the composite primary key. First admissions serialize on one window row and recheck capacity. The filter releases its connection before application logic runs. Only HMAC tags of remote addresses are persisted. Each admission removes up to two expired rows. Old tags can remain during idle periods and in backups. Treat them as sensitive. Flyway V43 also adds an outbox index for bounded retry sweeps. Schedule index creation with sufficient time and space.

Quota or capacity rejection returns HTTP 429 with Retry-After 60 and no-store. Database errors during shared quota checks block the request with a generic 503. The operations snapshot includes process-local counts of both outcomes. Do not automatically retry money movement. Check the original transaction status and statement first. Fixed windows allow boundary bursts. Callers behind the same NAT or proxy share a quota. Forwarded headers from callers are ignored. Use an appropriately configured trusted ingress for perimeter controls and real-client enforcement. The shared API quota does not distribute the independent authentication filter.

Each shared check consumes database resources. Measure request concurrency, acquisition latency, waiters, timeouts and database capacity across all replicas before changing BANK_DB_POOL_MAX, BANK_DB_POOL_MIN_IDLE or BANK_DB_POOL_TIMEOUT_MS. Pool limits remain per process. Keep headroom for maintenance and failover. A saturated database can also make the administration endpoint unavailable. Use independent infrastructure monitoring.

## Verification

The disposable live workflow starts two JVMs with an eight-request shared quota and two-client admission cap. It checks concurrent requests, address isolation, ignored forwarding headers, aggregate rejection counts, threshold configuration and expired-row cleanup. The notification regression runs two independent workers with separate database transactions, verifies distinct claims and acknowledges them without sending mail. Queue claims use earliest available time followed by ID, lock outbox rows only, and sweep at most 100 exhausted entries per claim. SMTP delivery retains its existing at-least-once semantics.
