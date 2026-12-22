# MySQL backup and recovery

CI runs a logical backup after Maven verification, hashes the dump, restores it into a separate disposable schema, compares ordered logical data dumps, table/view and trigger inventories, Flyway status and financial totals. The script is CI-only; never run it against production. No backup is uploaded to GitHub; temporary files are removed on exit. The disposable server is destroyed by CI.

Production requires encrypted offsite backups, managed credentials, restricted access, retention and deletion policy, binary-log point-in-time recovery, monitored backup failures, and periodic isolated restore drills. Agree RPO and RTO with the bank before deployment. Validate application startup, permissions, schema definitions, reconciliation, and recovery time on restored infrastructure. A logical CI restore is not evidence of production disaster recovery or regulatory compliance.
