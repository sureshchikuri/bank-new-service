# Administrator financial reports

Enable bank.reports.enabled=true. GET /api/admin/reports/{report} supports ACCOUNTS, DEPOSITS, LOANS, CREDIT_CARDS and TRANSACTIONS. All require administrator JWT and database role. Use afterId (exclusive) and limit (1–1000), then use the last first-column ID for the next page. TRANSACTIONS requires from and to inclusive IST dates, at most 31 days, and exports signed ledger postings, not unique transaction totals.

Reports are current database views, not a consistent snapshot across pages or certified financial statements. Loan outstanding is unpaid scheduled principal; overdue amount uses recorded overdue status. No customer names, PINs, tokens or identity documents are exported. Responses are CSV attachments with no-store caching. Dedicated MySQL report reconciliation and HTTP security tests remain pending.
