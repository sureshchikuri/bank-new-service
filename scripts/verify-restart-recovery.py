"""Two-stage synthetic recovery drill across an abrupt JVM stop. CI only."""
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid
from decimal import Decimal
from pathlib import Path

assert os.environ.get("GITHUB_ACTIONS") == "true"
assert os.environ.get("BANK_TEST_TRANSFER_ENABLED") == "true"
assert os.environ.get("BANK_DB_URL", "").startswith("jdbc:mysql://127.0.0.1:3306/bank_live_test?")
assert len(sys.argv) == 3 and sys.argv[1] in ("prepare", "verify")
stage, state_path = sys.argv[1], Path(sys.argv[2])
base = "http://127.0.0.1:8080/api"
recovery = "/transactions/transfer-recovery"
transfer = "/transactions/transfer-by-number"
lookup = "/transactions/transfer-status"

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

def request(path, token=None, body=None, key=None, expected=200):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if key:
        headers["Idempotency-Key"] = key
    data = None if body is None else json.dumps(body).encode()
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(base + path, data=data, headers=headers)
    try:
        with urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect()).open(req, timeout=25) as response:
            status = response.status
            content = response.read()
            payload = json.loads(content, parse_float=Decimal) if content else None
    except urllib.error.HTTPError as error:
        status = error.code
        error.close()
        payload = None
    assert status == expected, f"Unexpected HTTP {status} for {path} (expected {expected})"
    return payload

def login(email):
    return request("/auth/login", body={"email": email, "password": os.environ["BANK_TEST_TRANSFER_PASSWORD"]})["accessToken"]

first = login("browser-customer@example.invalid")
second = login("load-customer@example.invalid")
admin = login("browser-admin@example.invalid")
source = next(row for row in request("/accounts?size=100", first)["content"] if row["type"] == "SAVINGS")
target = next(row for row in request("/accounts?size=100", second)["content"] if row["type"] == "SAVINGS")

def balances():
    return [str(Decimal(str(request("/accounts/" + str(row["id"]), token)["balance"])))
            for row, token in ((source, first), (target, second))]

def payment(value):
    return {"sourceAccountId": source["id"], "destinationAccountNumber": target["accountNumber"], "amount": value}

if stage == "prepare":
    keys = {name: str(uuid.uuid4()) for name in ("settled", "open", "cancelled")}
    bodies = {name: payment(value) for name, value in (("settled", "1.07"), ("open", "2.08"), ("cancelled", "3.09"))}
    start = list(map(Decimal, balances()))
    for name in keys:
        prepared = request(recovery, first, bodies[name], keys[name])
        assert prepared["key"] == keys[name]
    receipt = request(transfer, first, bodies["settled"], keys["settled"])["transactionId"]
    request(recovery + "/cancel", first, {}, keys["cancelled"], 204)
    assert list(map(Decimal, balances())) == [start[0]-Decimal("1.07"), start[1]+Decimal("1.07")]
    request(lookup, first, bodies["open"], keys["open"], 404)
    assert {r["key"] for r in request(recovery, first)} == {keys["settled"], keys["open"]}
    # The file contains synthetic identifiers only; no token or password.
    original = request("/admin/monitoring/operations", admin)["instanceId"]
    with state_path.open("x") as stream:
        json.dump({"original": original, "keys": keys, "bodies": bodies, "receipt": receipt, "balances": balances()}, stream)
    state_path.chmod(0o600)
    print("RESTART_PREPARED settled=1 open=1 cancelled=1", flush=True)
else:
    state = json.loads(state_path.read_text())
    keys, bodies, receipt = state["keys"], state["bodies"], state["receipt"]
    assert balances() == state["balances"]
    # The fresh process has no previous HTTP counters; database state survives.
    snap = request("/admin/monitoring/operations", admin)
    assert all(r["requests"] == 0 for r in snap["http"])
    assert snap["instanceId"] != state["original"]
    for _ in range(24):
        fleet = request("/admin/monitoring/operations", admin)["fleet"]
        assert fleet["available"] and not fleet["truncated"]
        reports = {row["instanceId"]: row for row in fleet["instances"]}
        if (reports.get(state["original"], {}).get("stale") is True and
                reports.get(snap["instanceId"], {}).get("stale") is False):
            break
        time.sleep(.5)
    else:
        raise AssertionError("Expected a stale prior process and a fresh replacement")
    print("SERVER_RESTART_VERIFIED previousStale=true replacementFresh=true", flush=True)
    assert {r["key"] for r in request(recovery, first)} == {keys["settled"], keys["open"]}
    assert request(lookup, first, bodies["settled"], keys["settled"])["transactionId"] == receipt
    assert request(transfer, first, bodies["settled"], keys["settled"])["transactionId"] == receipt
    request(transfer, first, bodies["cancelled"], keys["cancelled"], 409)
    request(lookup, first, bodies["open"], keys["open"], 404)
    request(recovery+"/cancel", first, {}, keys["open"], 204)
    request(transfer, first, bodies["open"], keys["open"], 409)
    request(recovery+"/acknowledge", first, {}, keys["settled"], 204)
    assert request(recovery, first) == []
    assert balances() == state["balances"]
    # Same receipt appears exactly once among balanced ledger entries.
    cursor, matched = 0, 0
    for _ in range(20):
        rows = request(f"/admin/monitoring/transactions?afterId={cursor}&limit=100", admin)
        for row in rows:
            assert row["id"] > cursor
            cursor = row["id"]
            if cursor == receipt:
                assert row["status"] == "MATCHED" and row["postingCount"] == 2 and Decimal(row["netAmount"]) == 0
                matched += 1
        if len(rows) < 100:
            break
    assert matched == 1
    run = request("/admin/reconciliation/runs", admin)[0]
    run = request(f"/admin/reconciliation/advance?expectedRunId={run['id']}&startNew=true", admin, {})
    for _ in range(20):
        if run["phase"] == "COMPLETE":
            break
        run = request(f"/admin/reconciliation/advance?expectedRunId={run['id']}&startNew=false", admin, {})
    assert run["phase"] == "COMPLETE" and run["discrepancies"] == 0 and run["transactionsChecked"] >= 516
    print(f"RESTART_RECOVERY_VERIFIED sameReceipt=true noDuplicateDebit=true cancelledFenced=true openCancelled=true metricReset=true reconciledTransactions={run['transactionsChecked']}", flush=True)
