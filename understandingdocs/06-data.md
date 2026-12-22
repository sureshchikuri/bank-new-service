# Core data model and reconciliation

This logical diagram covers onboarding, accounts and the ledger. It omits product-specific tables and does not specify physical foreign keys.

```mermaid
erDiagram
  bank_users ||--o| customers : identifies
  customers ||--o{ bank_accounts : owns
  bank_users ||--o{ transaction_requests : initiates
  transaction_requests ||--|{ ledger_entries : groups
  bank_accounts o|--o{ ledger_entries : receives
```

| Record | Fields to follow | Meaning |
|---|---|---|
| bank_users | id, role, enabled | Login identity and permissions |
| [customers](../src/main/java/com/bank/customer/Customer.java) | id, user_id, pan_ciphertext | Profile linked to a unique user. Treat identity data as sensitive. |
| [bank_accounts](../src/main/java/com/bank/account/BankAccount.java) | id, customer_id, account_number, balance, status, version | Current state with a version for optimistic concurrency |
| [transaction_requests](../src/main/java/com/bank/ledger/TransactionRequest.java) | id, user_id, idempotency_key, request_hash | Identifies a logical instruction and its initiator |
| [ledger_entries](../src/main/java/com/bank/ledger/LedgerEntry.java) | transaction_id, posting_number, account_id, amount | Signed movement for one side of a transaction |

For the sample transfer, request 73 groups posting 1 for account 41 (−300.00) and posting 2 for account 42 (+300.00). For cash operations the second entry has a null account_id and offsets the account posting. The initiating admin and account owner can be different people.

## Check the books in the disposable test database

Run this read-only query after the [workflow test](03-setup.md), before cleanup. It includes requests missing both entries.

```sql
SELECT r.id, COUNT(e.id) AS postings, SUM(e.amount) AS net
FROM transaction_requests r
LEFT JOIN ledger_entries e ON e.transaction_id = r.id
GROUP BY r.id
HAVING COUNT(e.id) <> 2 OR SUM(e.amount) <> 0;
```

Expect zero rows for the paired postings described here. A balanced pair can still use the wrong accounts or amount. Also verify ownership, individual deltas and final balances against the original instruction. If a check fails, preserve the synthetic case and inspect the transaction path before changing data.

[Contents](README.md)
