# First contribution and troubleshooting

## Suggested first exercise

Test that a transfer to a frozen destination leaves the source unchanged. Search for existing coverage first. If covered, run that test and explain the rollback. Otherwise add a focused regression test using the fixture patterns in [CoreBankingWorkflowTest](../src/test/java/com/bank/CoreBankingWorkflowTest.java).

1. Start from updated main on a new topic branch. Use the [sandbox](03-setup.md) with synthetic users.
2. Fund an active source, freeze the destination as an admin and record both balances.
3. Submit an otherwise valid transfer with a fresh key. Expect 409. Re-read both balances and check that the failed key produced no committed request or postings.
4. Use a separate successful transfer as a control. Repeat it with the same key. Verify one receipt ID, one pair of postings and only one balance change.
5. Run the full build and evidence check. Review the diff for secrets and unrelated files. Include the scenario, expected results, tests run and any skipped checks in your PR.

## When something fails

| Symptom | First action |
|---|---|
| Successful Maven run but missing integration suites | Check BANK_TEST_DB_URL starts with jdbc:mysql: and run [test evidence verification](../scripts/verify-test-results.py) after a clean build. |
| MySQL connection refused | Check the container is running and the JDBC port matches the published host port. |
| Trigger creation fails | Verify the disposable container's startup option against the [workflow](../.github/workflows/maven.yml). Keep production permissions separate. |
| Login fails in a new test | Follow activation first. The workflow captures mocked mail. Never log a real activation code. |
| Product route unavailable | Compare feature flags on the test class to your active configuration. Avoid globally enabling products to make a test pass. |
| Security check fails | Inspect [the scanner](../scripts/check-resolved-dependencies.py) and [workflow](../.github/workflows/dependency-security.yml). Distinguish an incomplete lookup from an advisory. Trace the affected dependency with mvn dependency:tree and verify the fix. |
| Liveness succeeds but readiness fails | Check database connectivity and readiness state. See [deployment](../docs/deployment.md). |

## Before release

Review GitHub Actions on the exact commit. Confirm real MySQL tests ran, restore and packaged HTTPS passed, and the resolved dependency scan completed. A test certificate and disposable restore only cover the test environment.

Follow the [release checklist](../docs/release-checklist.md) for certificate trust, database TLS, secrets, live mail, monitoring, recovery objectives, load testing, independent review and approvals. Keep real funds and personal data out of development.

[Contents](README.md)
