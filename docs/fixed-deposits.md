# Fixed deposits

## Customer API

All endpoints require a customer JWT. Identity is derived from its subject.

| Method | Path | Purpose |
|---|---|---|
| POST | /api/fixed-deposits | Open from owned active account |
| GET | /api/fixed-deposits | List owned deposits (afterId, limit) |
| GET | /api/fixed-deposits/{id} | Retrieve owned deposit |
| POST | /api/fixed-deposits/{id}/premature-closure | Close early, if enabled |

Opening requires Idempotency-Key (1–128 ASCII letters, digits, dot, underscore, colon or hyphen) and JSON accountId, principal, tenureDays. Principal range is INR 1000–10000000, at most two decimal places. Tenure is at least seven days and at most ten years (API also limits days to 3660). Reuse the same key and payload for retries. Closure requires no client-supplied rate, amount or business date; repeat closure returns stored receipt.

## Lifecycle and settlement

ACTIVE transitions once to REDEEMED or CLOSED_EARLY. Opening debits the funding account; settlement credits the original account. Each posting has balanced ledger entries and is committed with the deposit update. Principal-first locking serializes competing settlement requests. Ineligible or blocked accounts must not bypass ledger controls.

## Policy and activation

Only explicitly approved effective rate cards may fund new deposits. Approved cards and bands are immutable. Premature closure uses the original card's shorter-tenure rate capped at the contracted rate, minus approved penalty points, floored at zero. Before seven days the proposed convention pays principal only. Missing penalty or ambiguous bands block early closure. Quarterly anniversary compounding and partial-quarter proration round final payout HALF_UP to paise. These are proposed conventions, not a claim of RBI approval. No additional overdue interest is calculated.

Both payout entry points are disabled by default:

```properties
bank.fixed-deposit.maturity.enabled=false
bank.fixed-deposit.maturity.cron=0 0 2 * * *
bank.fixed-deposit.premature-closure.enabled=false
```

The scheduler uses Asia/Kolkata, scans due active deposits in pages of 100, and retries failed active settlements on later runs. Monitor failures and reconcile payouts; investigate frozen/closed accounts and missing policy. Enable only after formal policy approval, operational review and deployment testing. Existing approved cards without a penalty require a separately approved remediation process; do not mutate them.

## Verification

Run `mvn clean verify` with Java 21 and a disposable MySQL database configured via BANK_TEST_DB_URL, BANK_TEST_DB_USER and BANK_TEST_DB_PASSWORD. CI configures MySQL trigger creation. Never point integration tests at production. Tests cover opening, ownership, idempotency, concurrency, rate-card immutability, maturity and early closure, rollback, ledger balance, scheduler paging and MVC authorization. MVC tests mock services; they are not a deployed full-stack test. Production readiness additionally requires real JWT/API deployment tests, policy approval, reconciliation and monitoring.
