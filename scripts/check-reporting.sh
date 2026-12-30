#!/usr/bin/env bash
# Single check for an independent monitoring host. Run with a scheduler deadline.
set -eu
unknown() {
  echo "BANK_REPORTING state=UNKNOWN"
  exit 3
}
config=${BANK_PROBE_MYSQL_FILE:-}
minimum=${BANK_SERVER_REPORTS_MINIMUM:-}
[[ $config == /* && -f $config && -r $config ]] || unknown
[[ $minimum =~ ^[1-9][0-9]{0,9}$ ]] && (( minimum <= 2147483647 )) || unknown
case "${BANK_PROBE_TRANSPORT:-tcp}" in
  tcp) options=(--protocol=TCP --ssl-mode=VERIFY_IDENTITY) ;;
  socket) options=(--protocol=SOCKET) ;;
  *) unknown ;;
esac

# V44 caps stale_after at 10800 seconds. Only two columns are required.
sql='SELECT /*+ MAX_EXECUTION_TIME(3000) */ COUNT(sampled_at)
     FROM operation_reports
     WHERE sampled_at BETWEEN UNIX_TIMESTAMP() - 10800 AND UNIX_TIMESTAMP()
       AND UNIX_TIMESTAMP() - sampled_at < stale_after'
recent=$(mysql --defaults-file="$config" "${options[@]}" --connect-timeout=5 \
    --batch --skip-column-names --execute="$sql" 2>/dev/null) || unknown
[[ $recent =~ ^(0|[1-9][0-9]{0,17})$ ]] || unknown
if (( recent == 0 )); then
  state=NONE
  code=2
elif (( recent < minimum )); then
  state=LOW
  code=1
else
  state=OK
  code=0
fi
echo "BANK_REPORTING state=$state recent=$recent minimum=$minimum"
exit "$code"
