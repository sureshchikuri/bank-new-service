"""CI-only, bounded HTTP load on the disposable bank_live_test database."""
import concurrent.futures
from decimal import Decimal
import json
import math
import os
import time
import urllib.error
import urllib.request
import uuid

assert os.environ.get("GITHUB_ACTIONS") == "true"
assert os.environ.get("BANK_TEST_TRANSFER_ENABLED") == "true"
assert os.environ.get("BANK_DB_URL", "").startswith("jdbc:mysql://127.0.0.1:3306/bank_live_test?")
BASE = "http://127.0.0.1:8080/api"
PASSWORD = os.environ["BANK_TEST_TRANSFER_PASSWORD"]
WORKERS = 32
UNIQUE = 512

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

def request(path, token=None, body=None, key=None, expected=(200,)):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if key:
        headers["Idempotency-Key"] = key
    data = None if body is None else json.dumps(body).encode()
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(BASE + path, data=data, headers=headers)
    start = time.monotonic()
    try:
        # One connection per submission: includes HTTP transport and token verification.
        with urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect()).open(req, timeout=25) as response:
            code = response.status
            payload = json.loads(response.read(), parse_float=Decimal)
    except urllib.error.HTTPError as error:
        code = error.code
        error.close()
        payload = None
    assert code in expected, f"Unexpected HTTP status {code} for {path}"
    return code, payload, (time.monotonic() - start) * 1000

def login(email):
    return request("/auth/login", body={"email": email, "password": PASSWORD})[1]["accessToken"]

def read(path, token):
    return request(path, token)[1]

def post(path, token, body, key=None, expected=(200,)):
    return request(path, token, body, key, expected)[1]

def amount(account):
    return Decimal(str(account["balance"]))

def payment(source, destination, value):
    return {"sourceAccountId": source["id"], "destinationAccountNumber": destination["accountNumber"], "amount": value}

def submit(job):
    token, body, key, expected = job
    code, payload, ms = request("/transactions/transfer-by-number", token, body, key, expected)
    return key, code, payload["transactionId"] if code == 200 else None, ms

def run_jobs(jobs, phase):
    start = time.monotonic()
    with concurrent.futures.ThreadPoolExecutor(max_workers=WORKERS) as pool:
        results = list(pool.map(submit, jobs))
    elapsed = time.monotonic() - start
    durations = sorted(item[3] for item in results)
    percentile = lambda q: durations[math.ceil(len(durations) * q) - 1]
    print(f"HTTP_LOAD phase={phase} workers={WORKERS} submissions={len(jobs)} elapsedMs={elapsed*1000:.2f} requestsPerSecond={len(jobs)/elapsed:.2f} p50Ms={percentile(.5):.2f} p95Ms={percentile(.95):.2f} p99Ms={percentile(.99):.2f} maxMs={durations[-1]:.2f}", flush=True)
    return results

first = login("browser-customer@example.invalid")
second = login("load-customer@example.invalid")
admin = login("browser-admin@example.invalid")
source = next(a for a in read("/accounts?size=100", first)["content"] if a["type"] == "SAVINGS")
profile = post("/customers/me", second, {"fullName": "Synthetic Load Customer", "dateOfBirth": "1991-01-01",
    "phone": "9999999998", "address": "Synthetic test address", "pan": "BBBBB1111B", "aadhaar": "300000000000"}, expected=(201,))
post(f"/admin/customers/{profile['id']}/kyc", admin, {"decision": "VERIFIED"})
target = post("/accounts", second, {"type": "SAVINGS"}, expected=(201,))
post("/admin/cash/deposit", admin, {"accountId": target["id"], "amount": "500.00"}, str(uuid.uuid4()))
source_start = amount(read("/accounts/" + str(source["id"]), first))
target_start = amount(read("/accounts/" + str(target["id"]), second))
assert source_start == Decimal("399.99") and target_start == Decimal("500.00")
endpoint = "/admin/monitoring/operations"
request(endpoint, expected=(401,))
request(endpoint, first, expected=(403,))
snapshot_before = read(endpoint, admin)
before = snapshot_before["http"][0]["requests"]
jobs = []
for index in range(UNIQUE):
    key = str(uuid.uuid4())
    if index % 2 == 0:
        job = (first, payment(source, target, "1.25"), key, (200,))
    else:
        job = (second, payment(target, source, "1.25"), key, (200,))
    jobs.extend((job, job))
receipts = {}
for key, code, ref, _ in run_jobs(jobs, "duplicate-replay"):
    assert code == 200
    assert receipts.setdefault(key, ref) == ref
assert len(receipts) == UNIQUE and len(set(receipts.values())) == UNIQUE
assert amount(read("/accounts/" + str(source["id"]), first)) == source_start
assert amount(read("/accounts/" + str(target["id"]), second)) == target_start

# Contention: more distinct debits than available balance. Rejections must not settle.
stress = [(first, payment(source, target, "100.00"), str(uuid.uuid4()), (200, 409)) for _ in range(20)]
results = run_jobs(stress, "insufficient-funds")
winners = {ref for _, code, ref, _ in results if code == 200}
assert len(winners) == int(source_start // Decimal("100.00"))
assert sum(code == 200 for _, code, _, _ in results) == len(winners)
assert not winners.intersection(receipts.values())
assert amount(read("/accounts/" + str(source["id"]), first)) == source_start - len(winners) * Decimal("100.00")
assert amount(read("/accounts/" + str(target["id"]), second)) == target_start + len(winners) * Decimal("100.00")

# Verify all observed receipts from the real ledger with bounded pages.
expected_ids = set(receipts.values()) | winners
found = set()
cursor = 0
for _ in range(10):
    rows = read(f"/admin/monitoring/transactions?afterId={cursor}&limit=100", admin)
    for row in rows:
        assert row["id"] > cursor
        cursor = row["id"]
        if row["id"] in expected_ids:
            assert row["status"] == "MATCHED" and row["postingCount"] == 2 and Decimal(row["netAmount"]) == 0
            found.add(row["id"])
    if len(rows) < 100:
        break
assert found == expected_ids
accounts = read("/admin/monitoring/accounts?limit=100", admin)
assert {source["id"],target["id"]}.issubset({a["id"] for a in accounts})
assert all(a["status"] == "MATCHED" and Decimal(a["difference"]) == 0 for a in accounts)
after = read(endpoint, admin)
http = after["http"][0]
assert http["requests"] - before >= len(jobs) + len(stress)
assert http["serverErrors"] == 0 and http["clientErrors"] >= 17 and http["meanMs"] >= 0
assert after["pool"]["maximum"] == 8 and after["pool"]["total"] <= 8
print(f"HTTP_LEDGER_VERIFIED unique={len(receipts)} stressSettled={len(winners)} stressRejected={20-len(winners)} reconciledAccounts={len(accounts)} httpObserved={http['requests']-before} poolMaximum={after['pool']['maximum']}", flush=True)

# Start another run after the browser's small run. Verify all batches and persisted report.
runs_path="/admin/reconciliation/runs"
request(runs_path, expected=(401,))
request(runs_path, first, expected=(403,))
previous=read(runs_path, admin)[0]
assert previous["phase"] == "COMPLETE"
def advance(expected_id, start_new):
    return post(f"/admin/reconciliation/advance?expectedRunId={expected_id}&startNew={str(start_new).lower()}",admin,{})
run=advance(previous["id"],True)
run_id=run["id"]
for _ in range(10):
    if run["phase"]=="COMPLETE":break
    run=advance(run_id,False)
assert run["phase"]=="COMPLETE" and run["transactionsChecked"]>=UNIQUE+3 and run["accountsChecked"]==3
assert run["discrepancies"]==0 and read(f"/admin/reconciliation/runs/{run_id}/findings",admin)==[]
assert read(runs_path,admin)[0]["id"]==run_id
request(f"/admin/reconciliation/advance?expectedRunId={previous['id']}&startNew=true",admin,{},expected=(409,))
print(f"PERSISTENT_RECONCILIATION accounts={run['accountsChecked']} transactions={run['transactionsChecked']} discrepancies={run['discrepancies']}",flush=True)

# Inject exactly one disposable-only inconsistency, exercise the secure HTTP review workflow,
# then restore the balance. Never enable external email in this workflow.
import subprocess
def seed_balance(delta):
    assert delta in ("+0.01","-0.01")
    subprocess.run(["docker","exec","-i",os.environ["MYSQL_CONTAINER"],"mysql","-ubank_test","-pci-test-only","bank_live_test"],
        input=f"UPDATE bank_accounts SET balance=balance{delta} WHERE id={int(source['id'])};\n",
        text=True,check=True,stdout=subprocess.DEVNULL)

seed_balance("+0.01")
try:
    discrepancy_run=advance(run_id,True)
    for _ in range(10):
        if discrepancy_run["phase"]=="COMPLETE":break
        discrepancy_run=advance(discrepancy_run["id"],False)
    assert discrepancy_run["phase"]=="COMPLETE" and discrepancy_run["discrepancies"]==1
    rid=discrepancy_run["id"]
    findings_path=f"/admin/reconciliation/runs/{rid}/findings"
    finding=read(findings_path,admin)[0]
    assert finding["kind"]=="ACCOUNT" and finding["resourceId"]==source["id"] and finding["difference"]=="0.01" and finding["reviewStatus"]=="OPEN"
    review_path=f"/admin/reconciliation/findings/{finding['id']}/review"
    claim={"expectedStatus":"OPEN","status":"INVESTIGATING","reason":None}
    request(review_path,first,claim,expected=(403,))
    assert post(review_path,admin,claim)["status"]=="INVESTIGATING"
    assert post(review_path,admin,claim)["status"]=="INVESTIGATING"
    request(review_path,admin,{"expectedStatus":"OPEN","status":"RESOLVED","reason":"RECHECK_MATCHED"},expected=(409,))
    # The operator disposition is synthetic; it must not change any account balance.
    before_review=amount(read("/accounts/"+str(source["id"]),first))
    assert post(review_path,admin,{"expectedStatus":"INVESTIGATING","status":"DISMISSED","reason":"TRANSIENT_OBSERVATION"})["status"]=="DISMISSED"
    assert amount(read("/accounts/"+str(source["id"]),first))==before_review
    assert read(findings_path,admin)[0]["reviewStatus"]=="DISMISSED"
    request("/admin/reconciliation/alerts",first,expected=(403,))
    queue=read("/admin/reconciliation/alerts",admin)
    assert len(queue)==1 and queue[0]["runId"]==rid and queue[0]["status"]=="PENDING" and queue[0]["attempts"]==0
    print("HTTP_REVIEW_ALERT_VERIFIED finding=1 disposition=DISMISSED duplicateAlerts=0 emailDisabled=true",flush=True)
finally:
    seed_balance("-0.01")
assert amount(read("/accounts/"+str(source["id"]),first))==source_start-len(winners)*Decimal("100.00")
