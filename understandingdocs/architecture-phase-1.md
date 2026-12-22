# Phase 1 · Authentication and activation

**How does a new user get access?**

```mermaid
flowchart TB
  User[New user] -->|Register| API[Authentication API]
  API --> Reg[Registration and activation]
  Reg --> DB[(User and activation records)]
  Reg --> Mail[Mail sender]
  Mail -.->|Activation code| User
  User -->|Verify code| Reg
  API -->|Login| Login[Credential and activation checks]
  Login --> DB
  Login -->|Valid and enabled| Token[Issue signed JWT]
  Token -->|Bearer token| Client[Authenticated client]
  Client --> Security[Spring Security]
  Security -->|Role checks| Features[Protected APIs]
```

Registration starts the process. The workflow test first tries to sign in before activation and receives 401. After the user verifies the emailed code, login returns a token. Later requests carry that token so the application can identify the caller.

Cylinders represent logical records in the shared MySQL database. Dotted arrows show background work or delivery.

[Login example](04-api.md) · [All diagrams](README.md#architecture-diagrams)

[Project · Project architecture](architecture-project.md) ← Previous | Next → [Phase 2 · Customer identity and accounts](architecture-phase-2.md)
