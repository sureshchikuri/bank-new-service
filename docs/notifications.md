# Email notifications

Enable with bank.notification.email.enabled=true, bank.notification.email.from and Spring Boot SMTP configuration. Keep credentials in secret storage. Configure SMTP connection, read and write timeouts well below the five-minute lease; require TLS in production.

The worker claims up to 20 events per poll, using MySQL SKIP LOCKED and a unique lease token. Acknowledgements are fenced by the token. Failures retry after five minutes, up to five claims; exhausted events become FAILED. A crashed worker's lease expires. Delivery is at-least-once attempted, not exactly once: SMTP acceptance followed by a crash can produce duplicate email. No sensitive financial details are included.

Disabled by default. Only customer-principal ledger events are currently queued. Teller beneficiary and other event notifications, verified email policy, failed-event operational tooling and live SMTP acceptance remain pending.
