"""Verify two real HTTP filters against the same disposable MySQL database."""
from concurrent.futures import ThreadPoolExecutor
import http.client
import json
import os
import subprocess
import time

if (not __debug__ or os.environ.get("GITHUB_ACTIONS") != "true"
        or os.environ.get("BANK_TEST_TRANSFER_ENABLED") != "true"
        or not os.environ.get("BANK_DB_URL","").startswith("jdbc:mysql://127.0.0.1:3306/bank_live_test?")):
    raise SystemExit("Requires the isolated live CI stack")

def sql(query):
    return subprocess.run(["docker","exec","-i",os.environ["MYSQL_CONTAINER"],"mysql",
        "-ubank_test","-pci-test-only","--batch","--skip-column-names","bank_live_test"],
        input=query,text=True,check=True,capture_output=True).stdout.strip()

def call(port, peer, path="/accounts", body=None, token=None, spoof=1):
    conn=http.client.HTTPConnection("127.0.0.1",port,timeout=10,source_address=(peer,0))
    try:
        headers={"X-Forwarded-For":f"192.0.2.{spoof}", "Content-Type":"application/json"}
        if token:
            headers["Authorization"]="Bearer "+token
        conn.request("GET" if body is None else "POST","/api"+path,
                     None if body is None else json.dumps(body),headers)
        response=conn.getresponse()
        data=response.read()
        if response.status==429:
            assert response.getheader("Retry-After")=="60"
            assert "no-store" in response.getheader("Cache-Control","")
            assert json.loads(data)=={"error":"rate_limit_exceeded"}
        return response.status, data
    finally:
        conn.close()

# Give the concurrent probe enough room within the server's fixed minute.
now=int(sql("SELECT UNIX_TIMESTAMP()"))
if now%60>40:
    time.sleep(61-now%60)
minute=int(sql("SELECT UNIX_TIMESTAMP() DIV 60"))
assert sql("SELECT COUNT(*) FROM api_quota_clients")=="0"
# Seed an expired tag to exercise bounded reclamation on a fresh admission.
sql("INSERT INTO api_quota_clients VALUES (1,UNHEX(REPEAT('AB',32)),1)")
with ThreadPoolExecutor(max_workers=8) as pool:
    codes=list(pool.map(lambda i:call(8080+i%2,"127.0.0.1",spoof=i+1)[0],range(24)))
assert codes.count(401)==8 and codes.count(429)==16, codes
for port in (8080,8081):
    assert call(port,"127.0.0.1")[0]==429
# A second peer retains its own quota. A third peer cannot exceed the admission cap.
code,payload=call(8080,"127.0.0.2","/auth/login",
    {"email":"browser-admin@example.invalid","password":os.environ["BANK_TEST_TRANSFER_PASSWORD"]})
assert code==200
token=json.loads(payload)["accessToken"]
assert call(8081,"127.0.0.3")[0]==429
snapshots=[]
for port in (8080,8081):
    code,payload=call(port,"127.0.0.2","/admin/monitoring/operations",token=token)
    assert code==200
    snapshot=json.loads(payload)
    assert snapshot.get("fleet") is None and snapshot["watch"] is not None
    limits=snapshot["limits"]
    assert limits["mode"]=="mysql" and limits["storeErrors"]==0
    assert limits["latencyWarningMs"]==750 and limits["poolWarningPercent"]==85
    snapshots.append(snapshot)
assert snapshots[0]["instanceId"]!=snapshots[1]["instanceId"]
assert sum(s["limits"]["rejected"] for s in snapshots)==19
assert int(sql("SELECT UNIX_TIMESTAMP() DIV 60"))==minute
assert sql("SELECT COUNT(*),SUM(accepted),MAX(accepted) FROM api_quota_clients")=="2\t11\t8"
print("SHARED_QUOTA_VERIFIED instances=2 concurrent=24 admitted=8 limited=16 maxClients=2 forwardingIgnored=true expiredRemoved=true thresholds=true")
