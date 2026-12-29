CREATE TABLE reconciliation_runs (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 started_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 completed_at TIMESTAMP(6) NULL,
 started_by BIGINT NULL,
 phase VARCHAR(16) NOT NULL DEFAULT 'ACCOUNTS',
 cursor_id BIGINT NOT NULL DEFAULT 0,
 account_ceiling BIGINT NOT NULL,
 transaction_ceiling BIGINT NOT NULL,
 accounts_checked BIGINT NOT NULL DEFAULT 0,
 transactions_checked BIGINT NOT NULL DEFAULT 0,
 discrepancies BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT chk_reconciliation_phase CHECK(phase IN ('ACCOUNTS','TRANSACTIONS','COMPLETE')),
 CONSTRAINT chk_reconciliation_complete CHECK((phase='COMPLETE' AND completed_at IS NOT NULL) OR (phase<>'COMPLETE' AND completed_at IS NULL))
);
CREATE TABLE reconciliation_findings (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 run_id BIGINT NOT NULL,
 kind VARCHAR(16) NOT NULL,
 resource_id BIGINT NOT NULL,
 posting_count BIGINT NULL,
 difference DECIMAL(65,2) NOT NULL,
 observed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_reconciliation_run FOREIGN KEY(run_id) REFERENCES reconciliation_runs(id),
 CONSTRAINT uq_reconciliation_finding UNIQUE(run_id,kind,resource_id),
 CONSTRAINT chk_reconciliation_kind CHECK(kind IN ('ACCOUNT','TRANSACTION'))
);
CREATE INDEX idx_reconciliation_findings ON reconciliation_findings(run_id,id);
CREATE TABLE reconciliation_scan_state (
 id INT PRIMARY KEY,
 current_run_id BIGINT NULL,
 CONSTRAINT fk_reconciliation_current FOREIGN KEY(current_run_id) REFERENCES reconciliation_runs(id)
);
INSERT INTO reconciliation_scan_state(id) VALUES (1);
