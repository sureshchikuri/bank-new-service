# Deployment preparation

Use Java 21 and Maven. Run mvn clean verify and supply the MySQL test environment for integration tests. Start with SPRING_PROFILES_ACTIVE=production and a valid PKCS12 keystore via BANK_TLS_KEYSTORE and BANK_TLS_KEYSTORE_PASSWORD. Supply BANK_DB_URL, BANK_DB_USER and BANK_DB_PASSWORD through a secret manager. Use a verified TLS MySQL connection (sslMode=VERIFY_IDENTITY) with trusted CA configuration. Default HTTPS port is 8443. No plaintext listener is configured in this profile. Do not expose development profile to public traffic.

Only GET /actuator/health/liveness and /actuator/health/readiness are publicly authorized; details and components are hidden. Readiness includes database connectivity; liveness does not. Other actuator routes remain denied. Restrict probe access at the network boundary. Configure distributed gateway rate limits for multiple replicas.

Business feature flags remain opt-in; enable only after policy approval and acceptance testing. This PR does not establish production readiness. CI has verified full startup, OpenAPI authorization, synthetic banking reconciliation, disposable backup/restore and packaged HTTPS using an ephemeral certificate. Production certificate trust, verified database TLS, live SMTP, production recovery and formal deployment acceptance remain outstanding.
