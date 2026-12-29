# Phase 2 · Customer identity and accounts

**Who can open or manage an account?**

```mermaid
flowchart TB
  Customer[Signed-in customer] --> Profile[Customer profile API]
  Profile --> Records[(Customers and KYC status)]
  Admin[Administrator] --> Review[Identity review]
  Review -->|KYC decision| Records
  Customer --> Accounts[Account controller]
  Accounts --> Service[Account service]
  Service -->|Find caller profile| Records
  Service -->|Open only after verification| Store[(Bank accounts)]
  Service -->|Read by owner| Store
  Admin --> Status[Account status API]
  Status -->|Lock and validate change| Store
```

KYC means Know Your Customer. A signed-in customer can have a profile while still waiting for identity verification. Opening an account at that point returns 403. Once verified, the customer can open a savings or current account. Closing requires a zero balance.

Cylinders represent logical records in the shared MySQL database.

[Account lifecycle](05-lld.md) · [All diagrams](README.md#architecture-diagrams)

[Phase 1 · Authentication and activation](architecture-phase-1.md) ← Previous | Next → [Phase 3 · Transfers, cash and statements](architecture-phase-3.md)
