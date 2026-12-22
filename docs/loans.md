# Loan management (Phase 6)

## Lifecycle
APPLIED -> APPROVED -> ACTIVE -> CLOSED, or APPLIED -> REJECTED.
Applications validate active account ownership and an effective approved product policy.
Approval records the policy ID, rate, administrator and timestamp. Disbursement credits
the linked account and creates the amortization schedule atomically. Full scheduled
installments debit the same account, in sequence, and the final payment closes the loan.
The overdue job marks pending installments strictly past their due date.

## Opt-in configuration
All public loan endpoints and the overdue job are disabled by default.
Enable only after reviewing approved policies, authorization and operational controls.

| Property | Purpose |
| --- | --- |
| bank.loan.application.enabled | Customer application |
| bank.loan.decision.enabled | Admin approval/rejection |
| bank.loan.disbursement.enabled | Admin disbursement |
| bank.loan.repayment.enabled | Customer repayment |
| bank.loan.query.enabled | Customer read APIs |
| bank.loan.overdue.enabled | Daily overdue processing |
| bank.loan.overdue.cron | Default 0 15 2 * * * (Asia/Kolkata) |

## Endpoints
| Method and path | Role |
| --- | --- |
| POST /api/loans (Idempotency-Key required) | CUSTOMER |
| POST /api/admin/loans/{id}/approve | ADMIN |
| POST /api/admin/loans/{id}/reject | ADMIN |
| POST /api/admin/loans/{id}/disburse | ADMIN |
| POST /api/loans/{id}/installments/{number}/pay | CUSTOMER |
| GET /api/loans/{id} | CUSTOMER |
| GET /api/loans/{id}/installments | CUSTOMER |

## Financial controls
Rates are configured in immutable approved policies, not asserted to be actual bank rates.
EMIs use decimal arithmetic, monthly interest and final-installment rounding adjustment.
Customer identity and ownership are checked before repayment. User locks serialize
financial operations; admin decisions/disbursements lock the administrator before the owner.
Ledger postings and loan state changes share a transaction. Retries return stored receipts.
Outstanding principal excludes paid installments and is zero before disbursement.
The schedule is bounded to 600 installments.

## Verification and limitations
Run mvn --batch-mode --no-transfer-progress clean verify with the disposable MySQL CI
environment (BANK_TEST_DB_URL, BANK_TEST_DB_USER, BANK_TEST_DB_PASSWORD).
Tests cover application replay, competing decisions, disbursement rollback and concurrency,
repayment rollback and concurrency, insufficient funds, closure, overdue boundaries and
ownership. MVC tests exercise role checks and request validation.
No partial payments, early settlement, late fees, automatic debit or credit underwriting.
Early scheduled payments use the contractual amount without interest recalculation.
Migrations V23/V24 assume no legacy active/closed loans or paid installments lacking
required metadata. Review existing data before deploying. Production rate approval,
regulatory review, operational monitoring and deployment acceptance remain outstanding.
