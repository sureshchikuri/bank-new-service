#!/usr/bin/env bash
set -euo pipefail
name="reporting-drill-$$"
image=prom/alertmanager:v0.28.1@sha256:27c475db5fb156cab31d5c18a4251ac7ed567746a2483ff264516437a39b15ba
config="$PWD/deploy/alertmanager.reporting.example.yml"
docker run --rm --network none --entrypoint /bin/amtool \
  -v "$config:/config.yml:ro" "$image" check-config /config.yml
docker run -d --name "$name" --network none --read-only \
  --tmpfs /state:rw,noexec,nosuid,nodev,size=32m,mode=1777 \
  -v "$config:/config.yml:ro" "$image" --config.file=/config.yml \
  --storage.path=/state --cluster.listen-address= --web.listen-address=127.0.0.1:9093 \
  --web.external-url=http://127.0.0.1:9093 >/dev/null
trap 'docker rm -f "$name" >/dev/null 2>&1 || true' EXIT
# The helper shares only the isolated container's loopback. No published ports.
docker run --rm --network "container:$name" --read-only \
  -v "$PWD/scripts/verify-alert-routing.py:/drill.py:ro" \
  -v "$PWD/deploy/bank-reporting.rules.yml:/rules.yml:ro" \
  python:3.12-alpine@sha256:3ed2b2d6f92e4b4fce1ae0ea0e6759f05799626387ec288962e947565ab7d3dc python -B /drill.py
