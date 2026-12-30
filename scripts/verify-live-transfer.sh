#!/usr/bin/env bash
set -euo pipefail
# This script is deliberately confined to the private CI workflow's disposable database.
[[ "${BANK_TEST_TRANSFER_ENABLED:-}" == true && "${BANK_DB_URL:-}" == jdbc:mysql://127.0.0.1:3306/bank_live_test\?* ]]
[[ -n "${MYSQL_CONTAINER:-}" && "${GITHUB_ACTIONS:-}" == true ]]
work=$(mktemp -d)
chmod 700 "$work"
backend_pid=""
frontend_pid=""
second_backend_pid=""
cleanup() {
  if [[ -n "$second_backend_pid" ]]; then kill "$second_backend_pid" 2>/dev/null || true; wait "$second_backend_pid" 2>/dev/null || true; fi
  if [[ -n "$frontend_pid" ]]; then kill "$frontend_pid" 2>/dev/null || true; wait "$frontend_pid" 2>/dev/null || true; fi
  if [[ -n "$backend_pid" ]]; then kill "$backend_pid" 2>/dev/null || true; wait "$backend_pid" 2>/dev/null || true; fi
  rm -rf "$work"
}
trap cleanup EXIT
export BANK_JWT_SECRET="$(openssl rand -base64 32)"
export BANK_KYC_KEY="$(openssl rand -base64 32)"
export BANK_TEST_TRANSFER_PASSWORD="$(openssl rand -hex 24)"
echo "::add-mask::$BANK_TEST_TRANSFER_PASSWORD"
hash="$(htpasswd -bnBC 12 bank "$BANK_TEST_TRANSFER_PASSWORD" | cut -d: -f2)"
# Apache emits $2y$ BCrypt hashes; Spring Security accepts this format.
[[ "$hash" == '$2'* ]]
mapfile -t jars < <(find target -maxdepth 1 -name '*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar')
[[ "${#jars[@]}" -eq 1 ]]
java -jar "${jars[0]}" > "$work/backend.log" 2>&1 &
backend_pid=$!
ready=false
for _ in $(seq 1 90); do
  if curl --silent --fail --max-time 3 http://127.0.0.1:8080/actuator/health/readiness >/dev/null; then ready=true; break; fi
  if ! kill -0 "$backend_pid" 2>/dev/null; then break; fi
  sleep 2
done
if [[ "$ready" != true ]]; then echo "Disposable backend failed readiness"; exit 1; fi
# Only enabled synthetic identities are seeded. KYC, accounts, funding and transfer use real HTTP APIs.
docker exec -i "$MYSQL_CONTAINER" mysql -ubank_test -pci-test-only bank_live_test <<SQL
INSERT INTO bank_users(email,password_hash,role,enabled) VALUES
('browser-customer@example.invalid','$hash','CUSTOMER',true),
('load-customer@example.invalid','$hash','CUSTOMER',true),
('browser-admin@example.invalid','$hash','ADMIN',true);
SQL
(cd bank-frontend && exec npm run dev -- --host 127.0.0.1) > "$work/frontend.log" 2>&1 &
frontend_pid=$!
ready=false
for _ in $(seq 1 60); do
  if curl --silent --fail --max-time 3 http://127.0.0.1:5173/ >/dev/null; then ready=true; break; fi
  if ! kill -0 "$frontend_pid" 2>/dev/null; then break; fi
  sleep 1
done
if [[ "$ready" != true ]]; then echo "Disposable frontend failed readiness"; exit 1; fi
(cd bank-frontend && npm run e2e:live -- transfer.spec.ts)
echo "Real transfer recovery and ledger reconciliation verified"
python3 scripts/verify-http-load.py
for _ in $(seq 1 10); do
  if grep -q 'BANK_PERFORMANCE state=ACTIVE signal=TRANSFER_LATENCY' "$work/backend.log"; then break; fi
  sleep 1
done
grep -q 'BANK_PERFORMANCE state=ACTIVE signal=TRANSFER_LATENCY' "$work/backend.log"
echo "PERFORMANCE_ALERT_VERIFIED transferLatency=true"

# Crash only the disposable JVM after acknowledged HTTP responses. Restart with
# the same database and synthetic cryptographic keys, not a different database.
umask 077
python3 scripts/verify-restart-recovery.py prepare "$work/restart.json"
kill -KILL "$backend_pid"
wait "$backend_pid" 2>/dev/null || true
backend_pid=""
java -jar "${jars[0]}" > "$work/backend-restarted.log" 2>&1 &
backend_pid=$!
ready=false
for _ in $(seq 1 90); do
  if curl --silent --fail --max-time 3 http://127.0.0.1:8080/actuator/health/readiness >/dev/null; then ready=true; break; fi
  if ! kill -0 "$backend_pid" 2>/dev/null; then break; fi
  sleep 2
done
if [[ "$ready" != true ]]; then echo "Restarted disposable backend failed readiness"; exit 1; fi
python3 scripts/verify-restart-recovery.py verify "$work/restart.json"

# Wait through the reporting grace period before starting the second process.
for _ in $(seq 1 15); do
  if grep -q 'BANK_COVERAGE state=LOW recent=1 minimum=2' "$work/backend-restarted.log"; then break; fi
  sleep 1
done
grep -q 'BANK_COVERAGE state=LOW recent=1 minimum=2' "$work/backend-restarted.log"

# Both JVMs share the same synthetic database and cryptographic configuration.
# Bind the second only to loopback and never enable scheduled external delivery.
BANK_DB_POOL_MAX=4 SERVER_PORT=8081 java -jar "${jars[0]}" > "$work/backend-second.log" 2>&1 &
second_backend_pid=$!
ready=false
for _ in $(seq 1 90); do
  if curl --silent --fail --max-time 3 http://127.0.0.1:8081/actuator/health/readiness >/dev/null; then ready=true; break; fi
  if ! kill -0 "$second_backend_pid" 2>/dev/null; then break; fi
  sleep 2
done
if [[ "$ready" != true ]]; then echo "Second disposable backend failed readiness"; exit 1; fi
python3 scripts/verify-multi-instance.py
for _ in $(seq 1 10); do
  if grep -q 'BANK_COVERAGE state=RESTORED recent=2 minimum=2' "$work/backend-restarted.log"; then break; fi
  sleep 1
done
grep -q 'BANK_COVERAGE state=RESTORED recent=2 minimum=2' "$work/backend-restarted.log"
echo "REPORT_COVERAGE_VERIFIED low=1 restored=2 minimum=2"

# Give the quota drill two fresh processes with a small, shared limit.
for pid in "$backend_pid" "$second_backend_pid"; do
  kill "$pid"
  wait "$pid" || true
done
backend_pid=""
second_backend_pid=""
# Confirm shared reporting can be disabled without disabling local metrics.
export BANK_SERVER_REPORTS_ENABLED=false
export BANK_API_QUOTA_STORE=mysql
export BANK_API_QUOTA_KEY="$(openssl rand -base64 32)"
export BANK_LATENCY_WARNING_MS=750
export BANK_POOL_WARNING_PERCENT=85
quota_args=(--bank.rate-limit.enabled=true --bank.rate-limit.requests-per-minute=8 --bank.rate-limit.max-clients=2)
java -jar "${jars[0]}" "${quota_args[@]}" > "$work/quota-one.log" 2>&1 &
backend_pid=$!
SERVER_PORT=8081 java -jar "${jars[0]}" "${quota_args[@]}" > "$work/quota-two.log" 2>&1 &
second_backend_pid=$!
for port in 8080 8081; do
  ready=false
  for _ in $(seq 1 60); do
    if curl --silent --fail --max-time 3 "http://127.0.0.1:$port/actuator/health/readiness" >/dev/null; then ready=true; break; fi
    if ! kill -0 "$backend_pid" || ! kill -0 "$second_backend_pid"; then break; fi
    sleep 2
  done
  if [[ "$ready" != true ]]; then echo "Quota verification JVM failed readiness on port $port"; exit 1; fi
done
python3 scripts/verify-shared-quota.py
