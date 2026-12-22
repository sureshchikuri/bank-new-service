# Low-level design: accounts and money movement

## Account lifecycle

[AccountController](../src/main/java/com/bank/account/AccountController.java) reads the user ID from the JWT subject. A JWT is the signed token presented by the client. The request body supplies the account type. [AccountService.open](../src/main/java/com/bank/account/AccountService.java) finds the customer, requires VERIFIED KYC and tries up to ten random 12-digit account numbers. It saves and flushes an available number. Exhausting all ten checks yields 503. The database uniqueness constraint remains important when concurrent callers pick the same number.

The response view contains id, accountNumber, type, status and balance. Listing defaults to page 0 and size 20, clamps size to 1–100 and sorts by ID. Single-account lookup uses both account and customer IDs.

Admin PATCH /api/admin/accounts/{id}/status locks the account before [BankAccount.changeStatus](../src/main/java/com/bank/account/BankAccount.java). ACTIVE permits postings. FROZEN blocks postings and may return to ACTIVE. Either can become CLOSED only at zero balance. CLOSED rejects further status changes. Invalid transitions map to 409.

## Transfer sequence

```mermaid
sequenceDiagram
  actor C as Customer client
  participant W as LedgerController
  participant S as LedgerService
  participant D as MySQL
  C->>W: Token, key, source, destination, amount
  W->>S: execute(userId, TRANSFER, ...)
  S->>D: Lock user row and look up key
  alt Same request already recorded
    S-->>W: Original receipt
  else Key used for different details
    S-->>W: Conflict
  else New instruction
    S->>D: Lock accounts in ascending ID order
    S->>S: Check ownership and apply both postings
    S->>D: Persist request, two entries and balances
    S-->>W: Receipt on successful commit
  end
  W-->>C: Receipt or error
```

[LedgerService.executeInternal](../src/main/java/com/bank/ledger/LedgerService.java) implements the following rules.

1. Validate the operation, IDs and key. Keys contain 1–80 letters from A–Z or a–z, digits, underscores or hyphens. Use BigDecimal with exact scale two. Values requiring rounding fail.
2. Lock the initiating bank_users row with FOR UPDATE. Compare the stored fingerprint for that user and key against the purpose, operation, IDs and normalized amount. This comparison precedes balance changes.
3. For a new transfer, [lockById](../src/main/java/com/bank/account/BankAccountRepository.java) takes pessimistic write locks in increasing ID order, reducing opposing lock-order conflicts. Check source ownership. Destination ownership is not required.
4. Debit the source and credit the destination. Each post requires ACTIVE status, a nonzero delta and a resulting nonnegative balance within precision 19. A rejected target must also undo the source debit through transaction rollback.
5. Flush the request to obtain its ID. Save two opposite postings and return a Receipt. The enclosing transactional method commits the unit of work. A flush alone does not commit.

## Reuse by other features

Admin cash uses the role-protected cash method. Internal fixed deposit funding and payout, loan disbursement and repayment, debit purchases and credit card repayments use MANDATORY propagation. Their caller must already have a transaction so the product change and money movement succeed or fail together. Keep these methods internal.

[Data model](06-data.md) · [Contents](README.md)
