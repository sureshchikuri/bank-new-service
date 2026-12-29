# Phase 6 · Loan applications and repayment

**What separates approval from receiving the money?**

```mermaid
flowchart TB
  C[Customer] --> Apply[Application service]
  Apply --> Loans[(Loans and decisions)]
  A[Administrator] --> Decision[Review and decision]
  Decision --> Policy[(Approved product policies)]
  Decision -->|Approve or reject| Loans
  A --> Pay[Disbursement service]
  Pay -->|Check approval and activate| Loans
  Pay -->|Credit account| Ledger[Shared ledger]
  Pay -->|Create instalments| Plan[(Repayment schedule)]
  C --> Repay[Repayment service]
  Repay -->|Debit account| Ledger
  Repay -->|Update instalment| Plan
  Repay -->|Close after final payment| Loans
  Job[Overdue processing] -.-> Plan
```

Approval records a decision. Disbursement credits the account and creates the repayment schedule together. Each EMI, or equated monthly instalment, reduces the amount due. The final repayment closes the loan.

Cylinders represent logical records in the shared MySQL database. Dotted arrows show background work or delivery.

[Product transaction boundaries](05-lld.md) · [All diagrams](README.md#architecture-diagrams)

[Phase 5 · Fixed deposits](architecture-phase-5.md) ← Previous | Next → [Phase 7 · Debit and credit cards](architecture-phase-7.md)
