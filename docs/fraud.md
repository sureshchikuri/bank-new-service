# Fraud monitoring foundation

Review-only rules evaluate outgoing ledger postings for configurable high-value amounts and transaction frequency in a trailing one-hour window. Thresholds are supplied to the internal scan service, not statutory limits. Alerts are deduplicated by transaction, account and rule. Alerts are not proof of fraud and do not automatically block transactions.

V36 adds alert storage and a ledger scan index. This initial service scans bounded batches on demand; scheduling, durable scan progress, administrator review APIs, operational threshold configuration and MySQL integration tests follow. Credit-only purchases are not covered by the ledger scan. No external reporting or regulatory compliance is implied.
