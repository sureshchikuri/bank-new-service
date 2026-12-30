#!/usr/bin/env bash
# The systemd unit provides a dedicated directory. Publish only fixed numeric fields.
set -euo pipefail
umask 077
directory=${STATE_DIRECTORY:?missing systemd state directory}
[[ $directory == /* && -d $directory ]]
script_dir=$(cd -- "$(dirname -- "$0")" && pwd)
rc=0
output=$(timeout --kill-after=2s 12s bash "$script_dir/check-reporting.sh" 2>/dev/null) || rc=$?
state=UNKNOWN
code=3
if [[ $output =~ ^BANK_REPORTING\ state=(OK|LOW|NONE)\ recent=([0-9]+)\ minimum=([0-9]+)$ ]]; then
  case "$rc:${BASH_REMATCH[1]}" in
    0:OK|1:LOW|2:NONE)
      state=${BASH_REMATCH[1]}
      code=$rc
      recent=${BASH_REMATCH[2]}
      minimum=${BASH_REMATCH[3]}
      ;;
  esac
fi

tmp=$(mktemp "$directory/.bank-reporting.XXXXXXXX")
trap 'rm -f -- "$tmp"' EXIT
{
  echo '# HELP bank_reporting_status 0 OK, 1 LOW, 2 NONE, 3 UNKNOWN.'
  echo '# TYPE bank_reporting_status gauge'
  echo "bank_reporting_status $code"
  echo '# TYPE bank_reporting_checked_seconds gauge'
  printf 'bank_reporting_checked_seconds %s\n' "$(date +%s)"
  if (( code != 3 )); then
    echo '# TYPE bank_reporting_recent gauge'
    echo "bank_reporting_recent $recent"
    echo '# TYPE bank_reporting_minimum gauge'
    echo "bank_reporting_minimum $minimum"
  fi
} > "$tmp"
chmod 0644 "$tmp"
mv -fT -- "$tmp" "$directory/bank-reporting.prom"
echo "BANK_REPORTING_PUBLISHED state=$state"
