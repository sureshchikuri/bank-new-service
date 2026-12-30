# Deployment preparation

Use Java 21 and Maven. Run mvn clean verify and supply the MySQL test environment for integration tests. Start with SPRING_PROFILES_ACTIVE=production and a valid PKCS12 keystore via BANK_TLS_KEYSTORE and BANK_TLS_KEYSTORE_PASSWORD. Supply BANK_DB_URL, BANK_DB_USER and BANK_DB_PASSWORD through a secret manager. Use a verified TLS MySQL connection (sslMode=VERIFY_IDENTITY) with trusted CA configuration. Default HTTPS port is 8443. No plaintext listener is configured in this profile. Do not expose development profile to public traffic.

Only GET /actuator/health/liveness and /actuator/health/readiness are publicly authorized; details and components are hidden. Readiness includes database connectivity; liveness does not. Other actuator routes remain denied. Restrict probe access at the network boundary. Configure distributed gateway rate limits for multiple replicas.

Business feature flags remain opt-in; enable only after policy approval and acceptance testing. This PR does not establish production readiness. CI has verified full startup, OpenAPI authorization, synthetic banking reconciliation, disposable backup/restore and packaged HTTPS using an ephemeral certificate. Production certificate trust, verified database TLS, live SMTP, production recovery and formal deployment acceptance remain outstanding.

## Performance monitoring and release assessment

Enable BANK_OPERATIONS_ENABLED=true and BANK_PERFORMANCE_WATCH_ENABLED=true together to sample in-process meters every 30 seconds (BANK_PERFORMANCE_WATCH_DELAY_MS). No browser, SQL query or public actuator access is needed for sampling. The existing admin endpoint still checks the current operator in the database. During a database outage rely on restricted logs and independent health monitoring.

- BANK_LATENCY_WARNING_MS defaults to 0 (off). Transfer submission and lookup use the rolling timer maximum, which may remain elevated for several samples. BANK_POOL_WARNING_PERCENT defaults to 100. A waiting client also triggers pressure.
- An increase in the cumulative timeout or quota failure count alerts for one sample interval, extending while errors continue. Missing pool statistics or a failed sample retain unresolved warnings. Unavailable Hikari timers omit acquisition statistics. Mean wait is process-wide, including warm-up.
- For centralized collection, forward only BANK_PERFORMANCE events with state ACTIVE or CLEARED, the fixed signal and the random process identifier to a restricted log sink. Deduplicate by instance and signal. Expire retired instances and alert independently on missing logs or stale samples. Process restarts reset the state. The service does not provision a log sink or send pages. The optional shared reports below retain a single snapshot per process.
- Keep request bodies, SQL values, authorization and idempotency headers, identifiers and raw URLs out of diagnostics. Selected sensitive records redact their string forms. This does not sanitize arbitrary JSON, individual fields, exception messages or third-party tracing. Validate proxy, tracing, log retention and access controls before rollout.
- CI runs synthetic marker checks over packaged HTTPS, exercises threshold transitions and verifies the admin UI. It compares two JVMs with Hikari maxima of 8 and 4, each with 96 authenticated GETs from 12 workers after warm-up. Both share one disposable database. CI checks balances, ledger counts and timeout deltas. The two JVMs have different histories. Re-run a representative sustained mixed workload on equivalent infrastructure before changing pool defaults.

Release remains gated on the environment checks above, an approved latency budget, capacity and failover evidence, log pipeline review and an operator drill confirming alert delivery and recovery.

## Shared server reports

Flyway V44 adds operation_reports. Leave BANK_SERVER_REPORTS_ENABLED unset to keep reporting off. To opt in, set it to true alongside BANK_OPERATIONS_ENABLED and BANK_PERFORMANCE_WATCH_ENABLED on all participating processes. Use a common MySQL schema per environment. Enable only after applying V44. Turning the flag off and restarting stops reads and writes without dropping data. Local metrics and log alerts continue independently.

The background writer runs at BANK_PERFORMANCE_WATCH_DELAY_MS (default 30000, allowed range 1000 to 3600000 ms for shared reports) on one daemon thread. It reads the latest sample, skipping unchanged timestamps. It uses the same database pool and can consume a connection during its update and cleanup. Include that load when sizing the pool. There is no write on the transfer path. The report contains the random process UUID, sample time, stale threshold, transition count and fixed alert names. Older samples are overwritten and short-lived signals can be missed between writes.

The existing no-store administrator operations endpoint returns an optional fleet object. Each process uses its own freshness threshold of three sample intervals rounded up to seconds, with a five-second minimum. Report ages use the database clock and include the age of the sample at write time. The response includes at most the 50 newest reports from the past 24 hours and indicates truncation. This view cannot identify a server that never reported. It cannot replace independent availability checks. A stale entry can outlive a normal deployment or restart.

- When a peer becomes stale, compare the process IDs against deployment activity and check independent health probes. Inspect restricted BANK_REPORTS state=UNAVAILABLE and state=RESUMED events for persistence problems. Check connectivity, connection pool saturation and migration status before restarting anything.
- A shared read failure returns available=false when administrator authentication and the local metrics path are still functional. If the database is down, the operator check can also fail. Keep external monitoring independent of this database.
- Each successful new write attempts to delete at most 100 rows older than 24 hours. Rows can remain longer if all writers stop. Backup copies follow the database retention policy.
- CI checks a terminated process, its replacement and a second JVM against disposable MySQL. It verifies customer denial, agreement between both server views, stale reports, the result cap, expiry cleanup and the disabled mode.

### Minimum reporting processes

Set BANK_SERVER_REPORTS_MINIMUM to the same nonnegative integer on each reporting process. The default 0 disables low-count alerts. The admin snapshot counts all recent reports, including rows outside the newest 50. Each report expires according to its own freshness threshold. The panel shows a shortfall immediately on refresh, including during startup.

With a positive minimum, each writer waits one local freshness interval after startup before checking the count once per reporting cycle. This adds a database count query per cycle, including cycles without new samples. Each observing process logs BANK_COVERAGE state=LOW on entering a shortfall and state=RESTORED on leaving it. Route events by environment and process. A database error is a reporting failure, never evidence of recovery.

This measures reporting coverage. A stopped process can still count until its freshness window expires. During rolling deployments both old and new processes may count. A process reporting a performance fault still counts. Verify expected replicas, health probes and database availability independently. If all writers stop there is no writer left to emit the alert.

### Independent reporting check

Run `bash scripts/check-reporting.sh` on a monitoring host outside the application deployment. Use Bash and the MySQL 8.4 client. Schedule it only for environments with shared reports enabled. A 30-second cadence and a hard 12-second process deadline are starting points. Alert separately if the scheduler stops delivering results. The script performs one bounded read and exits. It does not schedule itself or send notifications.

- Set BANK_PROBE_MYSQL_FILE to an absolute path to a restricted MySQL option file supplied by the secret manager. Use a dedicated OS identity with no other MySQL login paths. The client section needs host, user, password, database and ssl-ca for the primary database. TCP uses VERIFY_IDENTITY. BANK_PROBE_TRANSPORT=socket is only for a local Unix socket.
- Give the dedicated database principal SELECT on only sampled_at and stale_after in operation_reports. Keep credentials outside the repository and command line.
- Set BANK_SERVER_REPORTS_MINIMUM to a positive integer matching the deployment target. Zero or missing configuration returns UNKNOWN to avoid silently disabling an external check.

| Exit | Result | Operator response |
| --- | --- | --- |
| 0 | OK | Recent reports meet the minimum. Continue independent HTTP and database checks. |
| 1 | LOW | Check missing processes, rollout activity and reporting delays. |
| 2 | NONE | No recent reports. Investigate a possible total outage or disabled writers. |
| 3 | UNKNOWN | Verify configuration, database connectivity and privileges. Never treat a failed check as recovery. |

Treat external timeouts and unexpected codes as UNKNOWN. Reports remain recent until their individual freshness windows end. Allow for startup and deployment overlap when setting alert policy. Test the alert route with disposable infrastructure before enabling paging. CI verifies all four outcomes, including the interval when both JVMs have stopped.

### Optional systemd timer and Prometheus textfile output

The example in deploy/ runs independently of the banking application. Use a dedicated Linux monitoring host with systemd supporting LoadCredential, GNU coreutils, Bash and the MySQL client. The timer runs after five seconds and then every 30 seconds. A single service unit prevents overlapping runs. The publisher limits the probe to 12 seconds plus two seconds for forced termination. The service has a 20-second startup deadline.

1. Create a dedicated unprivileged bank-probe user and group. Install scripts/check-reporting.sh and scripts/publish-reporting.sh together under /opt/bank-reporting as root-owned files readable by that user. Keep both files and the directory unwritable by the probe.
2. Have the secret manager supply /etc/bank-reporting/mysql.cnf as a root-only client file. The unit uses systemd credentials to expose a private copy during execution. Use a CA path readable by the service outside home directories. Put only BANK_SERVER_REPORTS_MINIMUM with a positive value in /etc/bank-reporting/probe.env. Keep the file root-owned. The default transport is verified TCP.
3. Install deploy/bank-reporting.service and deploy/bank-reporting.timer under /etc/systemd/system. Run `systemctl daemon-reload` and `systemctl start bank-reporting.service`. Check the journal and /var/lib/bank-reporting/bank-reporting.prom before enabling the timer with `systemctl enable --now bank-reporting.timer`.
4. Configure the monitoring host's node exporter textfile collector to read /var/lib/bank-reporting. The file is atomically replaced and locally readable. It contains aggregate numeric counts, a status code and the Unix completion time. Keep the exporter on a restricted monitoring network. Use a separate monitoring system for the exporter itself.

The publisher exits successfully when it writes a result, including a failed probe. Monitor bank_reporting_status using the exit-code table above. UNKNOWN removes the recent and minimum gauges. Alert on a missing series, failed exporter scrape or `time() - bank_reporting_checked_seconds > 90` even when the last recorded status is OK. A failed unit start or file write can leave the previous result in place. Route and test alerts outside the banking service.

Disable the timer with `systemctl disable --now bank-reporting.timer` and stop the service before removing its metric file or retiring the target. CI validates the unit definitions and exercises the publisher with a simulated client, including timeout and recovery. It does not activate systemd or provision external monitoring.

### Prometheus alert rules

The optional deploy/bank-reporting.rules.yml file consumes the textfile gauges. Configure a dedicated scrape job named `bank-reporting` for the monitoring hosts with a scrape interval of 30 seconds or less. Keep one probe per job and instance pair, with stable environment-specific instance labels. Include the rules file in Prometheus rule_files and validate the configuration before reloading it. Load these rules only where reporting is expected.

| Alert | Condition | Response |
| --- | --- | --- |
| BankReportingLow | A fresh check reports partial coverage for one minute | Compare reporting processes against the deployment and rollout plan. |
| BankReportingNone | A fresh check reports zero recent processes for 30 seconds | Verify service health independently and check database connectivity. |
| BankReportingUnknown | A failed scrape, missing or invalid data, unknown result or missing job persists for 30 seconds | Check the timer journal, credential loading, database access, exporter and target discovery. |

The group evaluates every 30 seconds. A check more than 90 seconds old or more than 15 seconds in the future is unusable. If a coverage alert clears because the check stopped updating, investigate Unknown before concluding recovery. Total detection time includes report expiry, the timer, scraping, evaluation and the alert hold period.

Monitor expected target inventory separately. Removing one target from discovery while others remain can remove its time series without triggering the job-wide absence check. Monitor Prometheus and the downstream notification service independently as well. Configure receivers and routing in the deployment environment, then run a controlled delivery and recovery drill. CI runs promtool against synthetic data without contacting receivers.

### Alertmanager routing drill

Run `bash scripts/verify-alert-routing.sh` from the repository root with Docker. The script checks the example configuration with amtool, then starts a disposable Alertmanager and a synthetic webhook receiver sharing an isolated loopback network. It publishes no host ports. Image pulls require registry access. Promtool tests evaluate the expressions separately. The webhook drill injects synthetic alerts using the names and severity labels in the rule file.

| Condition | Example route | Verification |
| --- | --- | --- |
| BankReportingLow | reporting-warning | Partial coverage |
| BankReportingNone | reporting-critical | Zero recent reports |
| BankReportingUnknown | reporting-critical | Monitoring unavailable, including a missing instance label |
| Same outage name from another job | unmatched | Preserve default routing |

The drill checks firing, repeat suppression during a short interval and resolved notifications. An alert can resolve because monitoring became unavailable. Confirm fresh coverage and service health before closing an incident.

**The example is for local tests only.** Its receivers use loopback and its grouping intervals are intentionally short. Preserve your existing default route. Merge the two child routes before broader matching rules, retain environment and instance grouping, choose operational intervals and configure approved authenticated HTTPS receivers using managed secrets. Keep resolved delivery enabled. Verify that unmatched alerts still reach the existing fallback. Restrict webhook payload access and never include customer data or credentials in alert labels or annotations.

Before rollout, validate the merged configuration, test delivery with a non-production receiver, and confirm receipt and resolution with the responsible operator. To roll back, restore the previously validated routing configuration and confirm the existing receivers still work.

### Temporary receiver failures

The loopback receiver returns HTTP 503 on the first BankReportingNone delivery for each phase, firing and resolved. The test waits for a retry carrying the same group key, alert fingerprint and start time, then checks for one accepted delivery per phase within the observation window. The unrelated job and the other reporting conditions must still reach their intended receivers. These checks use synthetic alerts and do not verify any production destination.

For an incident, compare the time of the last successful dashboard refresh with the independent probe timestamp. Check Alertmanager delivery attempts and the receiver's own acceptance records. A receiver can commit work before its acknowledgment is lost. Handle retries idempotently, distinguish firing from resolved updates, and allow a later occurrence of the same alert. Check the full alert set when processing grouped notifications. The isolated drill does not establish exactly-once delivery or test a prolonged receiver outage.
