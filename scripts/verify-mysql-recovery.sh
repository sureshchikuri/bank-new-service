#!/usr/bin/env bash
set -euo pipefail
container="${1:?CI MySQL container ID required}"
: "${MYSQL_PWD:?CI root password required}"
# This script deliberately supports only the disposable CI schema.
[[ "${GITHUB_ACTIONS:-}" == true ]]
[[ "${BANK_TEST_DB_URL:-}" == 'jdbc:mysql://127.0.0.1:3306/bank_test?allowPublicKeyRetrieval=true&sslMode=DISABLED' ]]
start=$SECONDS
mysql_ci() { docker exec -i -e MYSQL_PWD "$container" mysql -uroot "$@"; }
work=$(mktemp -d)
chmod 700 "$work"
umask 077
trap 'rm -rf "$work"' EXIT
mysql_ci -e 'CREATE DATABASE bank_recovery_test'
docker exec -e MYSQL_PWD "$container" mysqldump -uroot --single-transaction --no-tablespaces --set-gtid-purged=OFF --routines --events --triggers bank_test > "$work/backup.sql"
test -s "$work/backup.sql"
(cd "$work"; sha256sum backup.sql > backup.sha256; sha256sum -c backup.sha256)
# A damaged backup must fail validation before it can be used for a restore.
mkdir "$work/damaged"
cp "$work/backup.sql" "$work/backup.sha256" "$work/damaged/"
printf '\n-- synthetic corruption\n' >> "$work/damaged/backup.sql"
if (cd "$work/damaged"; sha256sum --status -c backup.sha256); then
  echo "Corrupted backup unexpectedly passed checksum"; exit 1
fi
(cd "$work"; sha256sum -c backup.sha256)
mysql_ci bank_recovery_test < "$work/backup.sql"
# Compare complete table contents using deterministic logical dumps, excluding metadata.
for schema in bank_test bank_recovery_test; do
  docker exec -e MYSQL_PWD "$container" mysqldump -uroot --single-transaction --no-tablespaces --set-gtid-purged=OFF --no-create-info --skip-triggers --skip-comments --skip-add-locks --skip-disable-keys --skip-extended-insert --order-by-primary "$schema" > "$work/$schema.data"
done
cmp "$work/bank_test.data" "$work/bank_recovery_test.data"
# Compare schema object inventories and verify restored financial invariants.
for schema in bank_test bank_recovery_test; do
  mysql_ci -N -B -e "SELECT TABLE_NAME,TABLE_TYPE FROM information_schema.TABLES WHERE TABLE_SCHEMA='$schema' ORDER BY TABLE_NAME; SELECT TRIGGER_NAME,EVENT_MANIPULATION,EVENT_OBJECT_TABLE,ACTION_TIMING FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA='$schema' ORDER BY TRIGGER_NAME;" > "$work/$schema.objects"
done
cmp "$work/bank_test.objects" "$work/bank_recovery_test.objects"
# Compare definitions, not merely object names, including indexes, check
# constraints, routines, events and triggers. Exclude volatile dump comments.
for schema in bank_test bank_recovery_test; do
  docker exec -e MYSQL_PWD "$container" mysqldump -uroot --no-data --no-tablespaces --set-gtid-purged=OFF --routines --events --triggers --skip-comments "$schema" > "$work/$schema.ddl"
done
cmp "$work/bank_test.ddl" "$work/bank_recovery_test.ddl"
mysql_ci -N -B bank_recovery_test -e 'SELECT COUNT(*) FROM flyway_schema_history WHERE success=0' | grep -x 0
# CI fixtures may deliberately contain inconsistent financial data; compare source and restored totals.
for schema in bank_test bank_recovery_test; do
  mysql_ci -N -B "$schema" -e 'SELECT COUNT(*),COALESCE(SUM(balance),0) FROM bank_accounts; SELECT COUNT(*),COALESCE(SUM(amount),0) FROM ledger_entries; SELECT COUNT(*),COALESCE(SUM(outstanding),0) FROM bank_cards;' > "$work/$schema.totals"
done
cmp "$work/bank_test.totals" "$work/bank_recovery_test.totals"
# The next CI step must boot the packaged application using only the restored
# schema. Grant access to the existing disposable CI account, never to a real user.
mysql_ci -e "GRANT ALL PRIVILEGES ON bank_recovery_test.* TO 'bank_test'@'%'"
echo "Disposable database backup and restore verified"
echo "RECOVERY_DRILL_VERIFIED checksum=true corruptedBackupRejected=true fullData=true schemaDefinitions=true financialTotals=true elapsedSeconds=$((SECONDS-start))"
