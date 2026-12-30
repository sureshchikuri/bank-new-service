# Deployment preparation

Use Java 21 and Maven. Run mvn clean verify and supply the MySQL test environment for integration tests. Start with SPRING_PROFILES_ACTIVE=production and a valid PKCS12 keystore via BANK_TLS_KEYSTORE and BANK_TLS_KEYSTORE_PASSWORD. Supply BANK_DB_URL, BANK_DB_USER and BANK_DB_PASSWORD through a secret manager. Use a verified TLS MySQL connection (sslMode=VERIFY_IDENTITY) with trusted CA configuration. Default HTTPS port is 8443. No plaintext listener is configured in this profile. Do not expose development profile to public traffic.

Only GET /actuator/health/liveness and /actuator/health/readiness are publicly authorized; details and components are hidden. Readiness includes database connectivity; liveness does not. Other actuator routes remain denied. Restrict probe access at the network boundary. Configure distributed gateway rate limits for multiple replicas.

Business feature flags remain opt-in; enable only after policy approval and acceptance testing. This PR does not establish production readiness. CI has verified full startup, OpenAPI authorization, synthetic banking reconciliation, disposable backup/restore and packaged HTTPS using an ephemeral certificate. Production certificate trust, verified database TLS, live SMTP, production recovery and formal deployment acceptance remain outstanding.

## Performance monitoring and release assessment

Enable BANK_OPERATIONS_ENABLED=true and BANK_PERFORMANCE_WATCH_ENABLED=true together to sample in-process meters every 30 seconds (BANK_PERFORMANCE_WATCH_DELAY_MS). No browser, SQL query or public actuator access is needed for sampling. The existing admin endpoint still checks the current operator in the database. During a database outage rely on restricted logs and independent health monitoring.

- BANK_LATENCY_WARNING_MS defaults to 0 (off). Transfer submission and lookup use the rolling timer maximum, which may remain elevated for several samples. BANK_POOL_WARNING_PERCENT defaults to 100. A waiting client also triggers pressure.
- An increase in the cumulative timeout or quota failure count alerts for one sample interval, extending while errors continue. Missing pool statistics or a failed sample retain unresolved warnings. Unavailable Hikari timers omit acquisition statistics. Mean wait is process-wide, including warm-up.
- For centralized collection, forward only BANK_PERFORMANCE events with state ACTIVE or CLEARED, the fixed signal and the random process identifier to a restricted log sink. Deduplicate by instance and signal. Expire retired instances and alert independently on missing logs or stale samples. Process restarts reset the state. The service does not provision a log sink, send pages or aggregate replicas.
- Keep request bodies, SQL values, authorization and idempotency headers, identifiers and raw URLs out of diagnostics. Selected sensitive records redact their string forms. This does not sanitize arbitrary JSON, individual fields, exception messages or third-party tracing. Validate proxy, tracing, log retention and access controls before rollout.
- CI runs synthetic marker checks over packaged HTTPS, exercises threshold transitions and verifies the admin UI. It compares two JVMs with Hikari maxima of 8 and 4, each with 96 authenticated GETs from 12 workers after warm-up. Both share one disposable database. CI checks balances, ledger counts and timeout deltas. The two JVMs have different histories. Re-run a representative sustained mixed workload on equivalent infrastructure before changing pool defaults.

Release remains gated on the environment checks above, an approved latency budget, capacity and failover evidence, log pipeline review and an operator drill confirming alert delivery and recovery.
