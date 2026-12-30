#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
chmod 700 "$work"
pid=""
cleanup() {
  if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi
  rm -rf "$work"
}
trap cleanup EXIT
export BANK_TLS_KEYSTORE="file:$work/server.p12"
export BANK_TLS_KEYSTORE_PASSWORD="$(openssl rand -hex 24)"
export BANK_HTTPS_PORT=18443
export BANK_DB_URL="${BANK_TEST_DB_URL:?}"
export BANK_DB_USER="${BANK_TEST_DB_USER:?}"
export BANK_DB_PASSWORD="${BANK_TEST_DB_PASSWORD:?}"
export BANK_JWT_SECRET="$(openssl rand -base64 32)"
export BANK_KYC_KEY="$(openssl rand -base64 32)"
export SPRING_PROFILES_ACTIVE=production
keytool -genkeypair -alias bank -keyalg RSA -keysize 2048 -validity 1 -dname CN=localhost -ext SAN=dns:localhost -storetype PKCS12 -keystore "$work/server.p12" -storepass "$BANK_TLS_KEYSTORE_PASSWORD" -noprompt
keytool -exportcert -rfc -alias bank -keystore "$work/server.p12" -storepass "$BANK_TLS_KEYSTORE_PASSWORD" -file "$work/ca.pem"
mapfile -t jars < <(find target -maxdepth 1 -name '*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar')
[[ "${#jars[@]}" -eq 1 ]]
java -jar "${jars[0]}" > "$work/application.log" 2>&1 &
pid=$!
base="https://localhost:$BANK_HTTPS_PORT"
ready=false
for i in $(seq 1 90); do
  if curl --silent --fail --max-time 3 --cacert "$work/ca.pem" "$base/actuator/health/readiness" > "$work/health.json"; then ready=true; break; fi
  if ! kill -0 "$pid" 2>/dev/null; then break; fi
  sleep 2
done
if [[ "$ready" != true ]]; then echo "Production profile did not become ready"; exit 1; fi
python3 -c 'import json,sys; assert json.load(open(sys.argv[1])) == {"status":"UP"}' "$work/health.json"
curl --silent --fail --cacert "$work/ca.pem" --tlsv1.2 --tls-max 1.2 "$base/actuator/health/liveness" >/dev/null
curl --silent --fail --cacert "$work/ca.pem" --tlsv1.3 --tls-max 1.3 "$base/actuator/health/liveness" >/dev/null
if curl --silent --fail --max-time 5 --cacert "$work/ca.pem" --tlsv1.1 --tls-max 1.1 "$base/actuator/health/liveness" >/dev/null 2>&1; then echo "Unexpected TLS 1.1 success"; exit 1; fi
if curl --silent --fail --max-time 5 "http://localhost:$BANK_HTTPS_PORT/actuator/health/liveness" >/dev/null 2>&1; then echo "Unexpected plaintext success"; exit 1; fi
for endpoint in /api/accounts /actuator/env /v3/api-docs; do
  code=$(curl --silent --cacert "$work/ca.pem" -o /dev/null -w '%{http_code}' "$base$endpoint")
  [[ "$code" == 401 || "$code" == 403 ]]
done
echo "Packaged production profile HTTPS and endpoint security verified"

# Synthetic markers only. Never dump the response or service logs to Actions.
code=$(curl --silent --max-time 10 --cacert "$work/ca.pem" -o "$work/invalid" -w '%{http_code}' \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: privacy-marker-key' \
  --data '{"email":"privacy-marker-invalid","password":"privacy-marker-password"}' \
  "$base/api/auth/login?test=privacy-marker-query")
[[ "$code" == 400 ]]
code=$(curl --silent --max-time 10 --cacert "$work/ca.pem" -o "$work/unauthorized" -w '%{http_code}' \
  -H 'Authorization: Bearer privacy-marker-token' "$base/api/accounts")
[[ "$code" == 401 || "$code" == 403 ]]
if grep -Fq 'privacy-marker-' "$work/application.log" "$work/invalid" "$work/unauthorized"; then
  echo "Unexpected synthetic marker in service log or error response"
  exit 1
fi
echo "PRODUCTION_LOG_PRIVACY_VERIFIED validation=true authorization=true"
