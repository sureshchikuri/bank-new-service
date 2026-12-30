#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export STATE_DIRECTORY="$work/results"
mkdir "$STATE_DIRECTORY"
export BANK_PROBE_MYSQL_FILE="$work/empty.cnf" BANK_SERVER_REPORTS_MINIMUM=2
touch "$BANK_PROBE_MYSQL_FILE"
cat > "$work/mysql" <<'MOCK'
#!/bin/bash
case "$TEST_RESULT" in
  failure) echo synthetic-private-marker >&2; exit 1 ;;
  timeout) sleep 30; echo 2 ;;
  *) echo "$TEST_RESULT" ;;
esac
MOCK
chmod 700 "$work/mysql"
export PATH="$work:$PATH"
file="$STATE_DIRECTORY/bank-reporting.prom"
verify_publish() {
  local message
  message=$(TEST_RESULT="$1" bash scripts/publish-reporting.sh 2>&1)
  [[ "$message" == "BANK_REPORTING_PUBLISHED state=$2" ]]
  grep -qx "bank_reporting_status $3" "$file"
  grep -Eq '^bank_reporting_checked_seconds [0-9]+$' "$file"
  [[ $(stat -c %a "$file") == 644 ]]
  [[ $(find "$STATE_DIRECTORY" -type f | wc -l) == 1 ]]
  if grep -q synthetic-private-marker "$file"; then exit 1; fi
  if [[ "$2" == UNKNOWN ]]; then
    if grep -Eq 'bank_reporting_(recent|minimum)' "$file"; then exit 1; fi
  else
    grep -qx "bank_reporting_recent $1" "$file"
    grep -qx 'bank_reporting_minimum 2' "$file"
  fi
}
verify_publish 2 OK 0
verify_publish 1 LOW 1
verify_publish 0 NONE 2
verify_publish failure UNKNOWN 3
verify_publish synthetic-private-marker UNKNOWN 3
verify_publish timeout UNKNOWN 3
verify_publish 3 OK 0
echo 'REPORT_PUBLISHER_VERIFIED low=true none=true error=true timeout=true recovery=true'
