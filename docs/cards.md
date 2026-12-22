# Card management (simulation only)

Cards are issued by administrators to verified customers with active accounts. One nonclosed card per account and type is permitted. Tokens are random identifiers, last-four values are synthetic, and no real PAN or CVV is stored. Demo PINs are BCrypt hashed; three failed attempts block a card. An administrator can authorize reset; the owner chooses the replacement PIN.

## Opt-in endpoints

| Property (set true to enable) | Method and path | Role |
|---|---|---|
| bank.card.issuance.enabled | POST /api/admin/cards | ADMIN |
| bank.card.lifecycle.enabled | POST /api/cards/{id}/activate | CUSTOMER |
| bank.card.lifecycle.enabled | POST /api/cards/{id}/block | CUSTOMER |
| bank.card.lifecycle.enabled | POST /api/admin/cards/{id}/authorize-reset | ADMIN |
| bank.card.debit-purchase.enabled | POST /api/cards/{id}/debit-purchases | CUSTOMER |
| bank.card.credit.enabled | POST /api/cards/{id}/credit-purchases | CUSTOMER |
| bank.card.credit.enabled | POST /api/cards/{id}/credit-repayments | CUSTOMER |
| bank.card.query.enabled | GET /api/cards/{id} | CUSTOMER |
| bank.card.query.enabled | GET /api/cards/{id}/transactions | CUSTOMER |

Issuance, purchases and repayments require Idempotency-Key. Completed same-key requests return the original receipt; changed amounts conflict. Purchase PIN failures return explicit outcomes, not successful payment receipts. History accepts inclusive from/to dates and zero-based page and size (maximum 100). Business dates for writes are server-side Asia/Kolkata.

## Financial integrity

User row locks precede card/account locks. Debit purchases and credit repayments use mandatory ledger transactions; credit purchases increase outstanding without debiting deposits. Credit repayment from the linked active account is permitted even when the card is blocked. Per-card daily limits and total credit limits are enforced. Repayment restores available credit but not the daily purchase allowance.

V30 adds an immutable credit journal and balanced accounting view with simulated clearing accounts. Internal CreditCardReconciliationService.differences(afterId,limit) detects outstanding discrepancies and missing or incorrect source postings without changing balances. It is not external settlement reconciliation.

## Verification

Maven verification includes unit, MVC and MySQL tests when BANK_TEST_DB_URL, BANK_TEST_DB_USER and BANK_TEST_DB_PASSWORD are configured. Use a disposable database: committed immutable accounting fixtures remain. Tests cover ownership, PIN blocking, idempotency, rollback, credit limits, reconciliation and competing financial requests.

## Production boundaries

No real payment network, PAN, CVV, production PIN processing, underwriting, billing cycles, interest, chargebacks, external settlement or certified general ledger. Administrator-selected limits are demo terms, not approved underwriting policies. HTTPS, rate limiting, audit controls, secrets management, independent security review and regulatory acceptance are required before deployment.
