# First local run with disposable MySQL

Use Bash, Git, JDK 21, Maven, Docker and Python 3. On Windows use WSL with Docker integration. This path runs the application inside a Spring test with simulated HTTP requests and mocked mail. You do not need a live mailbox or production credentials.

## 1. Get the project

```bash
git clone https://github.com/sureshchikuri/bank-new-service.git
cd bank-new-service
mvn -version
docker info
python3 --version
```

Confirm Maven reports Java 21. If you already have a checkout, start at its root. While this guide is in review, use `git switch understandingdocs` after fetching the branch.

## 2. Start a private test database

Use a fresh shell with no production settings. Run the blocks in the same shell. These throwaway passwords and disabled database TLS apply only to this loopback sandbox. Port 3307 must be free.

```bash
export BANK_TEST_DB_USER=bank_test
export BANK_TEST_DB_PASSWORD=ci-test-only
export BANK_TEST_DB_URL='jdbc:mysql://127.0.0.1:3307/bank_test?allowPublicKeyRetrieval=true&sslMode=DISABLED'
db=$(docker run -d --rm -p 127.0.0.1:3307:3306 \
  -e MYSQL_DATABASE=bank_test -e MYSQL_USER="$BANK_TEST_DB_USER" \
  -e MYSQL_PASSWORD="$BANK_TEST_DB_PASSWORD" -e MYSQL_ROOT_PASSWORD=ci-root-only \
  mysql:8.4 --log-bin-trust-function-creators=1)
for attempt in {1..60}; do
  docker exec "$db" mysql -h127.0.0.1 -ubank_test -pci-test-only bank_test -e 'SELECT 1' && break
  sleep 2
done
```

Wait for a successful result of 1. Initial connection failures during startup are common. If the loop ends without success, inspect `docker logs "$db"` before continuing. The trigger setting mirrors [CI](../.github/workflows/maven.yml) and applies only to this container.

## 3. Run the example, then the full build

```bash
mvn -Dtest=CoreBankingWorkflowTest test
mvn --batch-mode --no-transfer-progress clean verify && python3 scripts/verify-test-results.py
```

Check that the first test actually ran. Missing database variables can cause skips. The Python check reads Surefire XML and requires successful cases from five key suites. Inspect skip counts too. CI separately checks backup recovery, packaged HTTPS and dependency security.

## 4. Clean up

```bash
docker stop "$db"
unset db BANK_TEST_DB_URL BANK_TEST_DB_USER BANK_TEST_DB_PASSWORD
```

Stopping this disposable container discards its data. For a standalone packaged service, follow [release candidate](../docs/release-candidate.md) and [deployment configuration](../docs/deployment.md). Runtime uses BANK_DB_* variables. The test variables above are separate.

[Contents](README.md)
