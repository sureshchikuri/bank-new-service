# Phase 4 · Cheque books and clearing

**When does a cheque change the balance?**

```mermaid
flowchart TB
  C[Customer] -->|Request book| Books[Cheque book service]
  A[Administrator] -->|Issue book| Books
  Books --> DB[(Cheque books and cheques)]
  C -->|Stop eligible cheque| Stop[Stop instruction]
  Stop --> DB
  A --> Present[Presentation checks]
  Present -->|Check current status| DB
  Present -->|Presented cheque| Review[Clearing and return service]
  A -->|Clear or return| Review
  Review -->|Insufficient funds or return| Return[Record return]
  Return --> DB
  Review -->|Successful clearing| Settle[Atomic settlement]
  Settle -->|Store transaction reference| DB
  Settle --> Ledger[(Account and ledger postings)]
```

Issuing a cheque book does not move money. The simulated clearing service records a successful settlement with its transaction reference. The workflow also exercises repeated clearing, insufficient funds, administrator returns and an attempt to present a stopped cheque.

Cylinders represent logical records in the shared MySQL database.

[Cheque workflow test](../src/test/java/com/bank/CoreBankingWorkflowTest.java) · [All diagrams](README.md#architecture-diagrams)

[Phase 3 · Transfers, cash and statements](architecture-phase-3.md) ← Previous | Next → [Phase 5 · Fixed deposits](architecture-phase-5.md)
