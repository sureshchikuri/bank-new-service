# Phase 3 · Transfers, cash and statements

**How does the system avoid moving money twice?**

```mermaid
flowchart TB
  Customer[Customer] --> Transfer[Transfer API]
  Admin[Administrator] --> Cash[Cash API]
  Transfer --> Service[Ledger service]
  Cash --> Service
  subgraph Tx[One database transaction]
    Service --> Retry[Lock user and check request key]
    Retry --> Requests[(Transaction requests)]
    Retry -->|New instruction| Post[Lock accounts and validate posting]
    Post --> Accounts[(Account balances)]
    Post --> Entries[(Two opposite ledger entries)]
    Post -->|Record request| Requests
  end
  Retry -->|Matching replay| Receipt[Original receipt]
  Customer --> Query[Owner-scoped statement query]
  Query --> Entries
```

A transfer of 300 from A to B records −300 and +300 together. Retrying the same request with its original key returns the same receipt. Reusing the key for a different amount returns 409. Cash movements have an offsetting entry without a second customer account.

Cylinders represent logical records in the shared MySQL database.

[Transaction design](05-lld.md) · [All diagrams](README.md#architecture-diagrams)

[Phase 2 · Customer identity and accounts](architecture-phase-2.md) ← Previous | Next → [Phase 4 · Cheque books and clearing](architecture-phase-4.md)
