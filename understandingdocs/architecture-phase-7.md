# Phase 7 · Debit and credit cards

**Why do debit and credit purchases affect different records?**

```mermaid
flowchart TB
  A[Administrator] --> Issue[Tokenized card issuance]
  Issue --> Cards[(Card records and status)]
  C[Customer] --> Lifecycle[PIN activation and blocking]
  Lifecycle --> Cards
  C --> Purchase[Simulated purchase]
  Purchase -->|Check status| Cards
  Purchase -->|Debit| Debit[Daily limit check]
  Debit -->|Debit account| Ledger[Shared ledger]
  Purchase -->|Credit| Credit[Available credit check]
  Credit --> Journal[(Credit receivable journal)]
  C --> Repay[Credit repayment]
  Repay -->|Debit account| Ledger
  Repay -->|Reduce amount owed| Journal
  Check[Reconciliation] --> Journal
```

A debit purchase uses funds in the linked account. A credit purchase increases the amount owed. Paying the credit balance later debits the account and records a reduction in the debt. This project simulates purchases without a live card network.

Cylinders represent logical records in the shared MySQL database.

[Card workflow test](../src/test/java/com/bank/CoreBankingWorkflowTest.java) · [All diagrams](README.md#architecture-diagrams)

[Phase 6 · Loan applications and repayment](architecture-phase-6.md) ← Previous | Next → [Phase 8 · Audit, notifications and fraud monitoring](architecture-phase-8.md)
