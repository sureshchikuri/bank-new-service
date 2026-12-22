# A customer's first transfer

Imagine Mira using a banking app. The screens collect her instructions. This project is the service behind those screens. It decides which instructions are allowed and keeps the records. You can follow this example without installing anything.

## From sign-up to an account

1. Mira registers and verifies a code sent by email. Until activation, the login in this example fails.
2. She signs in and completes a customer profile. A login identifies who signed in. A profile holds the personal details used for customer checks.
3. An administrator reviews her identity. This is called **KYC**, short for Know Your Customer. If Mira tries to open an account before verification, the service refuses.
4. Once verified, she opens a savings account A and a current account B. Each starts at zero. An administrator records cash operations. Mira cannot add cash simply by sending a request herself.

## Where did the money go?

These are the opening steps of the [automated banking example](../src/test/java/com/bank/CoreBankingWorkflowTest.java). The numbers are illustrative monetary units.

| Action | A | B | Combined |
|---|---:|---:|---:|
| Open both accounts | 0 | 0 | 0 |
| Deposit 1,000 into A | 1,000 | 0 | 1,000 |
| Withdraw 100 from A | 900 | 0 | 900 |
| Move 300 from A to B | 600 | 300 | 900 |

A **balance** tells Mira how much is in an account now. The **ledger** records how it changed. The transfer has two entries, −300 and +300. Their sum is zero because the money stayed within these two accounts. A cash withdrawal, by contrast, reduces their combined balance.

## What if the screen freezes?

Mira may lose the response after the bank records her transfer. The app sends a unique reference with the instruction, called an **idempotency key**. Retrying the same instruction with that key returns the original receipt if it already succeeded. A fresh key can cause a second transfer. Changing the amount while reusing the original key causes a conflict.

## Other products

A fixed deposit sets aside funds under agreed terms. A loan advances funds with repayment obligations. Card and cheque workflows simulate payments. Passing their tests does not establish a connection to a payment network. Product availability depends on configuration and approved policies.

[Continue to architecture](02-architecture.md) · [Contents](README.md)
