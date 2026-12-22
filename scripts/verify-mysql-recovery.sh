#!/usr/bin/env bash
set -euo pipefail
container="${1:?CI MySQL container ID required}"
: "${MYSQL_PWD:?CI root password required}"
# This script deliberately supports only the disposable CI schema.
mysql_ci() { docker exec -i -e MYSQL_PWD "$container" mysql -uroot "$@"; }
work=$(mktemp -d)
chmod 700 "$work"
trap 'rm -rf "$work"' EXIT
mysql_ci -e 'CREATE DATABASE bank_recovery_test'
docker exec -e MYSQL_PWD "$container" mysqldump -uroot --single-transaction --no-tablespaces --set-gtid-purged=OFF --routines --events --triggers bank_test > "$work/backup.sql"
test -s "$work/backup.sql"
(cd "$work"; sha256sum backup.sql > backup.sha256; sha256sum -c backup.sha256)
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
mysql_ci -N -B bank_recovery_test -e 'SELECT COUNT(*) FROM flyway_schema_history WHERE success=0' | grep -x 0
# CI fixtures may deliberately contain inconsistent financial data; compare source and restored totals.
for schema in bank_test bank_recovery_test; do
  mysql_ci -N -B "$schema" -e 'SELECT COUNT(*),COALESCE(SUM(balance),0) FROM bank_accounts; SELECT COUNT(*),COALESCE(SUM(amount),0) FROM ledger_entries; SELECT COUNT(*),COALESCE(SUM(outstanding),0) FROM bank_cards;' > "$work/$schema.totals"
done
cmp "$work/bank_test.totals" "$work/bank_recovery_test.totals"
echo "Disposable database backup and restore verified"
