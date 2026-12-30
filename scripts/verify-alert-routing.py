"""Synthetic Alertmanager routing drill, confined to a loopback-only network."""
from collections import Counter
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from pathlib import Path
from queue import Empty, Queue
import re
from threading import Thread
import time
from urllib.request import Request, build_opener, ProxyHandler
from urllib.error import URLError

events = Queue()


class Receiver(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        events.put((self.path, payload))
        self.send_response(204)
        self.end_headers()


routes = {
    "BankReportingLow": "reporting-warning",
    "BankReportingNone": "reporting-critical",
    "BankReportingUnknown": "reporting-critical",
    "OtherJob": "unmatched",
}
# Use the rule file's severity labels. The fourth case has the same name and
# severity as the outage alert but must follow the existing default route.
rules = Path("/rules.yml").read_text()
labels = dict(re.findall(r"- alert: (\w+).*?severity: (\w+)", rules, re.S))
assert set(labels) == set(routes) - {"OtherJob"}
start = datetime.now(timezone.utc) - timedelta(seconds=10)
base = "http://127.0.0.1:9093"
client = build_opener(ProxyHandler({}))


def submit(resolved=False):
    end = datetime.now(timezone.utc) + timedelta(seconds=-1 if resolved else 120)
    batch = []
    for case in routes:
        name = "BankReportingNone" if case == "OtherJob" else case
        job = "other" if case == "OtherJob" else "bank-reporting"
        values = {"alertname": name, "job": job, "severity": labels[name], "environment": "synthetic"}
        # The absent-job alert has no instance label.
        if case != "BankReportingUnknown":
            values["instance"] = "fixture"
        batch.append({"labels": values, "startsAt": start.isoformat(), "endsAt": end.isoformat()})
    req = Request(base + "/api/v2/alerts", json.dumps(batch).encode(), {"Content-Type": "application/json"})
    with client.open(req, timeout=5) as response:
        assert response.status == 200


def receive(status):
    seen = Counter()
    deadline = time.monotonic() + 25
    while len(seen) < len(routes):
        try:
            path, payload = events.get(timeout=max(0, deadline - time.monotonic()))
        except Empty:
            raise AssertionError(f"Missing {status} events: {set(routes) - set(seen)}") from None
        assert payload["status"] == status and len(payload["alerts"]) == 1
        alert = payload["alerts"][0]
        assert alert["status"] == status
        case = "OtherJob" if alert["labels"]["job"] == "other" else alert["labels"]["alertname"]
        assert path == "/" + routes[case] and payload["receiver"] == routes[case]
        seen[case] += 1
    assert all(count == 1 for count in seen.values())


with HTTPServer(("127.0.0.1", 18080), Receiver) as server:
    Thread(target=server.serve_forever, daemon=True).start()
    for _ in range(30):
        try:
            with client.open(base + "/-/ready", timeout=2) as response:
                if response.status == 200:
                    break
        except URLError:
            time.sleep(.5)
    else:
        raise AssertionError("Alertmanager did not become ready")
    submit()
    receive("firing")
    submit()
    time.sleep(3)
    assert events.empty(), "Unexpected repeat notification"
    submit(resolved=True)
    receive("resolved")
    server.shutdown()
print("ALERT_ROUTING_VERIFIED warning=true critical=true fallback=true repeatSuppressed=true resolved=true")
