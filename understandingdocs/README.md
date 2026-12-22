# Understanding bank-new-service

This is a Java backend for banking workflows. Start with one example, then follow the same example through the API, code and database. These notes describe the 0.1.0-rc.1 baseline at [1e2de14](https://github.com/sureshchikuri/bank-new-service/commit/1e2de14a695c074605a37d44e31b90b2539e3356).

| Your goal | Read in order |
|---|---|
| Understand the business without coding | [A customer's first transfer](01-banking-basics.md) |
| See how the application fits together | [Architecture and boundaries](02-architecture.md) |
| Build and test on your computer | [Developer setup](03-setup.md) |
| Understand a request and its response | [API walkthrough](04-api.md) |
| Change a business rule | [Low-level design](05-lld.md) and [data model](06-data.md) |
| Deliver a change | [First contribution, troubleshooting and release checks](07-contributing.md) |

**First exercise** — predict both account balances after the transfer, run the workflow test, then find the assertions that confirm your answer. Use synthetic data throughout. The candidate has no approval here for real funds or customer information.

When changing a route, status, table or workflow, update the corresponding page and its example in the same PR. The source and migrations take precedence if these notes drift.
