# High-level architecture

See the [project diagram](architecture-project.md) and [eight phase diagrams](README.md#architecture-diagrams) for a feature-by-feature view.

[BankApplication](../src/main/java/com/bank/BankApplication.java) starts one Spring Boot application. The feature packages share a process and database. A method call can cross from a loan or deposit service into the ledger while keeping the same database transaction.

```mermaid
flowchart LR
  Client[API client] -->|HTTPS in production| Security
  subgraph App[Spring Boot application]
    Security[Spring Security] --> Web[MVC controllers]
    Web --> Services[Feature services]
    Services --> Ledger[Ledger service]
    Services --> Data[JPA repositories]
    Ledger --> Data
    Migration[Flyway]
  end
  Data --> DB[(MySQL)]
  Migration --> DB
  Services -->|Activation email| Mail[SMTP server]
  Monitor[Health probes] --> Security
  Security --> Health[Actuator health]
  Health -->|Readiness| DB
```

## Responsibilities

| Area | Responsibility | Start reading |
|---|---|---|
| Identity and customer | Activate a login, authenticate, maintain a profile and review KYC | [Customer](../src/main/java/com/bank/customer/Customer.java) |
| Accounts | Open accounts, restrict reads to the owner, manage account state | [AccountService](../src/main/java/com/bank/account/AccountService.java) |
| Ledger | Coordinate balance changes, retries and paired postings | [LedgerService](../src/main/java/com/bank/ledger/LedgerService.java) |
| Deposit, loan, card and cheque | Apply product-specific rules around funding, payments and settlement | [Workflow scenarios](../src/test/java/com/bank/CoreBankingWorkflowTest.java) |
| Persistence | Flyway applies schema changes. Hibernate validates mappings. Spring Data JPA manages database access. | [Configuration](../src/main/resources/application.yml) |

## Boundaries that matter when changing code

- A JSON request crosses a trust boundary. Controllers validate fields and require roles. A customer role alone cannot prove ownership. Services use the authenticated identity to scope reads and debits.
- The database transaction protects related writes. A network timeout can still hide a successful commit from the caller. See [retry handling](05-lld.md).
- Email delivery depends on SMTP. A database commit alone gives no evidence that a message reached an inbox.
- The [production profile](../src/main/resources/application-production.yml) enables TLS and rate limiting. The [deployment guide](../docs/deployment.md) calls for gateway limits across replicas. Liveness checks application state. Readiness also checks database connectivity.
- OpenAPI and Swagger UI are disabled in the base configuration. Use the [worked requests](04-api.md) and tests when exploring the default setup.

[Contents](README.md)
