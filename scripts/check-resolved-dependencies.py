import json
import re
import time
import urllib.request
import urllib.error
from pathlib import Path

packages = set()
for line in Path("target/resolved-dependencies.txt").read_text().splitlines():
    line = re.sub(r"\x1b\[[0-9;]*m", "", line).strip()
    match = re.match(r"^([^:\s]+):([^:\s]+):[^:\s]+:(?:[^:\s]+:)?([^:\s]+):(compile|runtime|test|provided|system)(?:\s|$)", line)
    if match:
        group, artifact, version, scope = match.groups()
        packages.add((group + ":" + artifact, version))
    elif re.search(r":(?:compile|runtime|test|provided|system)(?:\s|$)", line):
        raise SystemExit("Unparsed dependency: " + line)
if len(packages) < 20 or not any(n == "org.springframework.security:spring-security-core" for n, v in packages):
    raise SystemExit("Incomplete resolved dependency inventory")
packages = sorted(packages)
findings = []
for offset in range(0, len(packages), 50):
    batch = packages[offset:offset+50]
    payload = {"queries": [{"package": {"ecosystem": "Maven", "name": n}, "version": v} for n,v in batch]}
    req = urllib.request.Request("https://api.osv.dev/v1/querybatch", data=json.dumps(payload).encode(), headers={"Content-Type": "application/json"})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as response:
                results = json.load(response)["results"]
            break
        except (urllib.error.URLError, TimeoutError):
            if attempt == 3:
                raise
            time.sleep(2 ** attempt)
    if len(results) != len(batch):
        raise SystemExit("Incomplete OSV response")
    for (name, version), result in zip(batch, results):
        if result.get("next_page_token"):
            raise SystemExit("Paginated OSV response requires review")
        for vuln in result.get("vulns", []):
            findings.append((name, version, vuln["id"]))
print(f"Checked {len(packages)} resolved Maven package versions")
for finding in findings:
    print("OSV finding:", *finding)
if findings:
    raise SystemExit(f"{len(findings)} advisory matches require review")
print("No OSV advisory matches for resolved package versions")
