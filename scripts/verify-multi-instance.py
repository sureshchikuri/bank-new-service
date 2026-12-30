"""CI-only second-posting rollback and cross-instance concurrency drill."""
import json
import os
import subprocess
import concurrent.futures
import threading
import time
import math
import urllib.error
import urllib.request
import uuid
from decimal import Decimal

assert os.environ.get("GITHUB_ACTIONS") == "true"
assert os.environ.get("BANK_TEST_TRANSFER_ENABLED") == "true"
assert os.environ.get("BANK_DB_URL", "").startswith("jdbc:mysql://127.0.0.1:3306/bank_live_test?")
assert os.environ.get("MYSQL_CONTAINER")
recovery = "/transactions/transfer-recovery"
transfer = "/transactions/transfer-by-number"
lookup = "/transactions/transfer-status"

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

def request(path, token=None, body=None, key=None, expected=200, port=8080, with_status=False):
    assert port in (8080, 8081)
    base = f"http://127.0.0.1:{port}/api"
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
    allowed = (expected,) if isinstance(expected, int) else expected
    assert status in allowed, f"Unexpected HTTP {status} for {path} (expected {expected})"
    return (status, payload) if with_status else payload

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


def sql(statement):
    # Only the CI MySQL service, fixed disposable schema, synthetic account IDs.
    return subprocess.run(["docker","exec","-i",os.environ["MYSQL_CONTAINER"],
        "mysql","-ubank_test","-pci-test-only","--batch","--skip-column-names","bank_live_test"],
        input=statement, text=True, check=True, capture_output=True).stdout.strip()

def counts():
    return tuple(map(int, sql("SELECT (SELECT COUNT(*) FROM transaction_requests),(SELECT COUNT(*) FROM ledger_entries);").split()))

def money():
    return list(map(Decimal, balances()))

# Two separate application processes, not two calls to one server.
one = request("/admin/monitoring/operations", admin, port=8080)
two = request("/admin/monitoring/operations", admin, port=8081)
assert uuid.UUID(one["instanceId"]) != uuid.UUID(two["instanceId"])
assert (one["pool"]["maximum"], two["pool"]["maximum"]) == (8, 4)

# Fault injection targets only the second posting of one synthetic payment.
key = str(uuid.uuid4())
body = payment("0.37")
assert request(recovery, first, body, key)["key"] == key
start, before = money(), counts()
assert int(target["id"]) > 0
sql(f"""DELIMITER //
CREATE TRIGGER ci_reject_second_posting BEFORE INSERT ON ledger_entries FOR EACH ROW
BEGIN
    IF NEW.posting_number=2 AND NEW.account_id={int(target["id"])} AND NEW.amount=0.37 THEN
        SIGNAL SQLSTATE '23000' SET MESSAGE_TEXT='CI synthetic second posting rejection';
    END IF;
END//
DELIMITER ;
""")
try:
    request(transfer, first, body, key, (409, 500), port=8080)
    assert money() == start and counts() == before
    request(lookup, first, body, key, 404, port=8081)
    assert {r["key"] for r in request(recovery, first, port=8081)} == {key}
finally:
    sql("DROP TRIGGER ci_reject_second_posting;")
# Same key can settle once, on the other instance, after fault removal.
receipt = request(transfer, first, body, key, port=8081)["transactionId"]
assert request(lookup, first, body, key, port=8080)["transactionId"] == receipt
assert request(transfer, first, body, key, port=8080)["transactionId"] == receipt
assert money() == [start[0]-Decimal("0.37"),start[1]+Decimal("0.37")]
assert counts() == (before[0]+1,before[1]+2)
request(recovery+"/acknowledge", first, {}, key, 204, port=8081)
print("ATOMIC_ROLLBACK_VERIFIED secondPostingRejected=true noPartialBalance=true noPartialLedger=true noIdempotencyRecord=true sameKeyRecovered=true",flush=True)

# Issue exactly the same key concurrently to different instances. Half the unique
# transfers travel in each direction, keeping synthetic balances unchanged.
before, start = counts(), money()
jobs = []
for i in range(64):
    key = str(uuid.uuid4())
    token, body = (first, payment("0.25")) if i%2==0 else (second, {
        "sourceAccountId":target["id"], "destinationAccountNumber":source["accountNumber"], "amount":"0.25"})
    jobs.extend((key, token, body, port) for port in (8080,8081))

def submit(job):
    key, token, body, port = job
    return key, request(transfer, token, body, key, port=port)["transactionId"]

receipts = {}
with concurrent.futures.ThreadPoolExecutor(max_workers=16) as pool:
    for key, ref in pool.map(submit, jobs):
        assert receipts.setdefault(key,ref)==ref
assert len(receipts)==len(set(receipts.values()))==64
assert counts() == (before[0]+64,before[1]+128)
assert money()==start

# Concurrent recovery preparation must converge to one key across instances;
# concurrently cancelling and settling that key must produce exactly one winner.
body = payment("0.41")
with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
    gate = threading.Barrier(2,timeout=10)
    def prepare(port):
        gate.wait()
        return request(recovery, first, body, str(uuid.uuid4()), port=port)["key"]
    keys = list(pool.map(prepare,(8080,8081)))
    assert keys[0]==keys[1]
    key=keys[0]
    gate=threading.Barrier(2,timeout=10)
    def cancel():
        gate.wait()
        return request(recovery+"/cancel",first,{},key,(204,409),port=8080,with_status=True)
    def settle():
        gate.wait()
        return request(transfer,first,body,key,(200,409),port=8081,with_status=True)
    cancel_future, settle_future = pool.submit(cancel), pool.submit(settle)
    cancelled, settled = cancel_future.result(),settle_future.result()
assert (cancelled[0],settled[0]) in ((204,409),(409,200))
if settled[0]==200:
    ref=settled[1]["transactionId"]
    assert request(lookup,first,body,key,port=8080)["transactionId"]==ref
    request(recovery+"/acknowledge",first,{},key,204,port=8080)
    assert money()==[start[0]-Decimal("0.41"),start[1]+Decimal("0.41")]
    assert counts()==(before[0]+65,before[1]+130)
else:
    request(transfer,first,body,key,409,port=8081)
    request(lookup,first,body,key,404,port=8081)
    assert money()==start and counts()==(before[0]+64,before[1]+128)
assert request(recovery,first,port=8081)==[]
# Both nodes share the same persistent reconciliation state.
run=request("/admin/reconciliation/runs",admin,port=8081)[0]
run=request(f"/admin/reconciliation/advance?expectedRunId={run['id']}&startNew=true",admin,{},port=8080)
for i in range(20):
    if run["phase"]=="COMPLETE":
        break
    run=request(f"/admin/reconciliation/advance?expectedRunId={run['id']}&startNew=false",admin,{},port=8080+i%2)
assert run["phase"]=="COMPLETE" and run["discrepancies"]==0 and run["transactionsChecked"]>=584
assert request("/admin/reconciliation/runs",admin,port=8081)[0]["id"]==run["id"]
print(f"MULTI_INSTANCE_VERIFIED instances=2 unique=64 submissions=128 duplicateDebits=0 prepareConverged=true cancelRaceWinner={'settled' if settled[0]==200 else 'cancelled'} reconciledTransactions={run['transactionsChecked']}",flush=True)

# Bounded, read-only comparison on disposable accounts. Reverse the order in
# round two. Never use hosted-runner timing as a production sizing threshold.
before, start = counts(), money()
def timed_read(port):
    begin = time.perf_counter()
    row = request(f"/accounts/{source['id']}", first, port=port)
    elapsed = 1000 * (time.perf_counter() - begin)
    assert Decimal(str(row["balance"])) == start[0]
    return elapsed

ports = (8080, 8081)
def pool_stats(port):
    snapshot = request("/admin/monitoring/operations", admin, port=port)
    stats = snapshot["acquisition"]
    assert stats["timeouts"] is not None and stats["count"] > 0
    assert stats["meanMs"] >= 0 and stats["recentMaxMs"] >= 0
    return stats

samples = {port: [] for port in ports}
with concurrent.futures.ThreadPoolExecutor(max_workers=12) as workers:
    for port in ports:
        list(workers.map(timed_read, [port] * 12))
    baseline = {port: pool_stats(port) for port in ports}
    for port in (8080, 8081, 8081, 8080):
        samples[port].extend(workers.map(timed_read, [port] * 48))
for port, maximum in zip(ports, (8, 4)):
    stats = pool_stats(port)
    values = sorted(samples[port])
    assert len(values) == 96
    assert stats["count"] >= baseline[port]["count"] + len(values)
    assert stats["timeouts"] == baseline[port]["timeouts"]
    print(f"POOL_BENCHMARK max={maximum} workers=12 reads={len(values)} "
          f"httpP50Ms={values[47]:.2f} httpP95Ms={values[math.ceil(.95*len(values))-1]:.2f} "
          f"processMeanAcquireMs={stats['meanMs']:.3f} newTimeouts=0", flush=True)
assert money() == start and counts() == before

# Check both admin views after concurrent activity. Only the pre-crash process is stale.
expected = {one["instanceId"], two["instanceId"]}
for port in ports:
    request("/admin/monitoring/operations", first, port=port, expected=403)
    for _ in range(20):
        fleet = request("/admin/monitoring/operations", admin, port=port)["fleet"]
        assert fleet["available"] and not fleet["truncated"]
        rows = fleet["instances"]
        assert all(set(row) == {"instanceId", "ageSeconds", "stale", "transitions", "active"} for row in rows)
        fresh = {row["instanceId"] for row in rows if not row["stale"]}
        if fresh == expected and len(rows) == 3 and fleet["coverage"] == {"recent":2,"minimum":2} and all(
                "TRANSFER_LATENCY" in row["active"] for row in rows if not row["stale"]):
            break
        time.sleep(.5)
    else:
        raise AssertionError("Missing peer report or latency alert")
assert counts() == before and money() == start
print("SHARED_REPORTS_VERIFIED fresh=2 stale=1 customerDenied=true alertsVisible=true", flush=True)
