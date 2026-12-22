# Transactional audit

V31 provides typed audit events and append-only update/delete protection. V32 records new ledger requests and card issuance requests using database triggers in the same transaction. Rollback removes uncommitted events and idempotent replay does not insert a second event. No historical backfill is performed.

LEDGER_POSTED identifies the ledger request principal, which may be the beneficiary rather than the initiating administrator for internal disbursements or settlements. CARD_ISSUED identifies the issuing administrator. Neither event stores credentials, PINs, tokens or KYC payloads.

Additional business-specific actor attribution, loan decisions, card lifecycle and credit purchases, failed security events, restricted queries, retention and external tamper-evident archival are pending. Database triggers do not protect against privileged schema changes. Audit IDs intentionally have no foreign key to preserve historical references.
