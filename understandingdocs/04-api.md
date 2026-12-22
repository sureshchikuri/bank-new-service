# API walkthrough

An API is the set of requests a client can send. POST submits an action, GET reads data and PATCH changes part of a record. The following is a selected map of the [integration test](../src/test/java/com/bank/CoreBankingWorkflowTest.java). IDs and credentials in examples are placeholders.

| Step | Request | Expected result in this example |
|---|---|---|
| Register | POST /api/auth/register | 202 accepted |
| Try login before activation | POST /api/auth/login | 401 unauthorized |
| Request and verify the emailed code | POST /api/auth/activation/request then POST /api/auth/activation/verify | 202 then 204 |
| Sign in again | POST /api/auth/login | Obtain a bearer token |
| Create profile | POST /api/customers/me | Retain the profile ID |
| Review identity as admin | POST /api/admin/customers/{profileId}/kyc | 200 with decision VERIFIED submitted |
| Open each account as customer | POST /api/accounts | 201 after verification, 403 before |
| Find account IDs | GET /api/accounts?page=0&size=20 | Customer's accounts sorted by ID |
| Record cash as admin | POST /api/admin/cash/deposit then POST /api/admin/cash/withdraw | Supply accountId, amount and a separate Idempotency-Key for each action |
| Transfer as customer | POST /api/transactions/transfer | 200 and a transaction ID |
| Read the result | GET /api/accounts/{id} | Read each owned account separately |

## Two worked requests

Use a customer token for both requests. Never put live tokens in a document or commit. Open the second account with type CURRENT.

```http
POST /api/accounts HTTP/1.1
Authorization: Bearer <customer-token>
Content-Type: application/json

{"type":"SAVINGS"}
```

Use the returned numeric IDs, distinct from the 12-digit account numbers. Assume A is 41, B is 42 and A has 900 after cash operations.

```http
POST /api/transactions/transfer HTTP/1.1
Authorization: Bearer <customer-token>
Content-Type: application/json
Idempotency-Key: example-transfer-001

{"sourceAccountId":41,"destinationAccountId":42,"amount":300.00}
```

An illustrative receipt is `{"transactionId":73}`. Read A and B to verify 600 and 300. Retry the identical request with the same key to retrieve 73. Changing the amount to 301 with that key should produce 409.

## Diagnosing a rejection

| Status | Check first |
|---|---|
| 400 | Distinct positive IDs, amount at least 0.01, at most 17 integer digits and two fractional digits, valid key |
| 401 | Login activation or token validity |
| 403 | Required role or account-opening KYC |
| 404 | Missing record or source outside customer ownership |
| 409 | Changed retry, insufficient funds or an account unavailable for posting |

See [AccountController](../src/main/java/com/bank/account/AccountController.java) and [LedgerController](../src/main/java/com/bank/ledger/LedgerController.java) for exact field constraints.

[Contents](README.md)
