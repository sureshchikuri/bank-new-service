# Project architecture

**How do the eight phases work together?**

```mermaid
flowchart TB
  Users[Customer and administrator clients] -->|HTTPS| Gate
  subgraph App[One Spring Boot application]
    Gate[Spring Security and rate limits] --> API[MVC controllers]
    API --> P1[1 · Authentication]
    API --> P2[2 · Customers and accounts]
    API --> P3[3 · Cash and transfers]
    API --> Products[4 · Cheques  /  5 · Deposits  /  6 · Loans  /  7 · Cards]
    Products -->|Account movements| L[Shared ledger]
    P3 --> L
    P2 --> Data[JPA and database access]
    P1 --> Data
    Products --> Data
    L --> Data
    API --> Ops[8 · Audit, notifications, fraud and reports]
    Ops --> Data
    Jobs[Scheduled workers] -.-> Ops
    Jobs -.-> Products
  end
  Data --> DB[(MySQL)]
  Flyway[Flyway migrations] --> DB
  P1 -->|Activation| SMTP[SMTP server]
  Ops -.->|Notifications| SMTP
  Probes[Health probes] --> Health[Actuator]
  Health -->|Readiness| DB
```

A customer signs in through Phase 1, opens a verified account in Phase 2 and transfers funds in Phase 3. Phases 4–7 add products that can use the same account balances. Phase 8 adds controls across these activities. The phase numbers record development history. They are not eight deployment units.

Solid arrows show synchronous calls or access to data. Dotted arrows show background work or delivery.

[Architecture notes](02-architecture.md) · [All diagrams](README.md#architecture-diagrams)

Next → [Phase 1 · Authentication and activation](architecture-phase-1.md)
