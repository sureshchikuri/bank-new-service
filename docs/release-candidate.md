# Release candidate 0.1.0-rc.1

Non-production candidate only. PR 110 Maven run 651 executed 195 tests, zero failures, errors or skips. The original OSV scan exited successfully but Maven Central returned HTTP 429, transitive resolution failed and 11 of 12 extracted packages were filtered. It is not sufficient security evidence. The replacement checks Maven-resolved dependency versions against OSV and fails on incomplete responses or advisory matches. Findings require remediation or documented review before release.

Build with Java 21: `mvn clean verify` with the disposable MySQL integration environment described in deployment.md. Package: `target/bank-new-service-0.1.0-rc.1.jar`. Start with `java -jar target/bank-new-service-0.1.0-rc.1.jar` after configuring the production profile and required secrets as documented. No tag or published release is created yet. See release-checklist.md for outstanding operational acceptance.
