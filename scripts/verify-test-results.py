from pathlib import Path
import xml.etree.ElementTree as ET

reports = list(Path("target/surefire-reports").glob("TEST-*.xml"))
if not reports:
    raise SystemExit("No Maven test reports")
required = {"com.bank.CoreBankingWorkflowTest", "com.bank.BankApplicationStartupTest",
            "com.bank.ledger.SpringLedgerIntegrationTest",
            "com.bank.deposit.SpringFixedDepositApprovedOpeningTest",
            "com.bank.loan.SpringLoanApplicationTest", "com.bank.card.SpringCardIssuanceTest"}
required.update({"com.bank.report.ServerReportsTest", "com.bank.common.SensitiveRecordTest", "com.bank.report.PerformanceWatcherTest"})
executed = set()
passed_cases = set()
totals = dict(tests=0, failures=0, errors=0, skipped=0)
for report in reports:
    suite = ET.parse(report).getroot()
    for key in totals:
        totals[key] += int(suite.get(key, "0"))
    for case in suite.findall("testcase"):
        if all(case.find(tag) is None for tag in ("skipped", "failure", "error")):
            executed.add(case.get("classname"))
            passed_cases.add((case.get("classname"), case.get("name")))
missing = required - executed
print("Regression totals:", totals)
if ("com.bank.ledger.SpringLedgerIntegrationTest", "concurrentRecoveryPreparationSettlementAndCancellationRemainAtomic") not in passed_cases:
    raise SystemExit("Concurrent transfer recovery regression did not execute")
if ("com.bank.ledger.SpringLedgerIntegrationTest", "concurrentBidirectionalLoadPreservesLedgerAndAuditPagination") not in passed_cases:
    raise SystemExit("Concurrent ledger load regression did not execute")
if ("com.bank.ledger.SpringLedgerIntegrationTest", "persistentReconciliationResumesAcrossBatchesAndRecordsDiscrepancies") not in passed_cases:
    raise SystemExit("Persistent reconciliation regression did not execute")
if ("com.bank.notification.SpringNotificationQueueTest", "independentWorkersDrainSameRecipientWithoutDuplicateClaims") not in passed_cases:
    raise SystemExit("Concurrent notification regression did not execute")
if missing or totals["failures"] or totals["errors"]:
    raise SystemExit(f"Regression gate failed; missing successful suites: {sorted(missing)}")
print("Required real database integration suites executed successfully")
