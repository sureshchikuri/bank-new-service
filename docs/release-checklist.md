# Release acceptance checklist

Development verification: Java 21 Maven clean verify, real MySQL integration suites, core banking workflows, simulated cards and cheques, fixed deposits and loans, financial reconciliation, disposable logical restore, packaged HTTPS smoke test. PR 109 build 641 passed. Re-run on final release commit.

Before release:
- [ ] Review resolved dependencies and vulnerability scan findings; remediate or formally accept risks. Configure Dependabot alerts in repository settings.
- [ ] Verify production certificate, MySQL TLS identity, secret rotation and least-privilege accounts.
- [ ] Validate live SMTP, distributed rate limiting, monitoring and incident response.
- [ ] Verify encrypted offsite backups, point-in-time recovery and agreed RPO/RTO.
- [ ] Approve actual product policies, KYC handling, retention and privacy controls.
- [ ] Perform load, penetration and independent security testing.
- [ ] Obtain operational, legal and regulatory acceptance before handling real funds.

Simulated card and cheque functionality is not a real payment network integration. Do not label this release production-ready based on CI alone. No release tag or deployment is created by this checklist.
