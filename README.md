# bank-new-service
bank services

### Transfer recovery audit and retention

Recovery preparation, acknowledgement and cancellation are audited transactionally in the existing append-only audit table using actor, action, internal recovery ID and timestamp only. Duplicate requests, failed actions and read-only receipt checks do not create lifecycle audit rows. Existing rows predating migration V39 do not receive fabricated audit history.

After approval of the organization's retention policy, enable `BANK_TRANSFER_RECOVERY_RETENTION_ENABLED=true` and set `BANK_TRANSFER_RECOVERY_RETENTION_DAYS` (default 90, range 1–3650 days; an engineering default, not a regulatory retention recommendation). An enabled administrator can POST `/api/admin/transfer-recovery/redact` to redact up to 100 eligible closed records per call. No automated job runs by default. Closed-at is recorded on transition, and pre-existing closed rows start their retention window at migration. Only the redundant destination number and amount are removed; the owner/source IDs, key, closure state and timestamps remain as the permanent fence. Ledger entries and transaction fingerprints remain untouched; cancelled keys can never post, and acknowledged keys can only replay the matching existing receipt. Redaction is recorded with the administrator as actor. Open records are not modified. Review legal holds and backup retention separately before enabling this operational feature.
