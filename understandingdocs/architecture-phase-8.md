# Phase 8 · Audit, notifications and fraud monitoring

**How do staff review activity and how are messages delivered?**

```mermaid
flowchart TB
  Client[API client] --> Limits[Rate limits and authorization]
  Limits --> Work[Protected business operations]
  Work -->|Audited events| Audit[(Append-only audit records)]
  Work -->|Queued notifications| Queue[(Notification outbox)]
  Worker[Notification worker] -.->|Claim pending work| Queue
  Worker -.-> SMTP[SMTP delivery]
  Scan[Scheduled fraud scan] -.-> Data[(Banking activity)]
  Rules[Configured rules] --> Scan
  Scan --> Alerts[(Fraud alerts)]
  Admin[Administrator] --> Review[Review and query APIs]
  Review --> Alerts
  Review --> Audit
  Admin --> Reports[CSV reporting]
  Reports --> Data
```

The audit trail preserves a record of covered actions. The outbox stores messages for a worker to deliver later. A queued message does not prove delivery. Fraud rules flag activity for administrator review. A flag alone does not establish wrongdoing.

Cylinders represent logical records in the shared MySQL database. Dotted arrows show background work or delivery.

[Operational checks](07-contributing.md) · [All diagrams](README.md#architecture-diagrams)

[Phase 7 · Debit and credit cards](architecture-phase-7.md) ← Previous
