# Phase 5 · Fixed deposits

**How are funds locked in and later paid out?**

```mermaid
flowchart TB
  C[Customer] --> API[Fixed deposit API]
  API -->|Open| Open[Opening service]
  Open -->|Reserve retry key| Requests[(Opening requests)]
  Open -->|Select approved terms| Rates[(Rate cards and bands)]
  Open -->|Save terms and rate reference| FD[(Fixed deposits)]
  Open -->|Fund deposit| Ledger[Shared ledger]
  Timer[Optional daily scheduler] -.-> Mature[Maturity service]
  API -->|Early closure if enabled| Early[Interest and penalty calculation]
  Early --> Rates
  Early --> Settle[Settlement]
  Mature --> Settle
  Settle -->|Update deposit state| FD
  Settle -->|Pay customer| Ledger
```

Opening a fixed deposit links an approved rate to the deposit and debits the account in the same transaction. At maturity the service calculates the payout. Early closure uses the applicable penalty rules. The two settlement paths must prevent a second payout.

Cylinders represent logical records in the shared MySQL database. Dotted arrows show background work or delivery.

[Funding and payout boundaries](05-lld.md) · [All diagrams](README.md#architecture-diagrams)

[Phase 4 · Cheque books and clearing](architecture-phase-4.md) ← Previous | Next → [Phase 6 · Loan applications and repayment](architecture-phase-6.md)
