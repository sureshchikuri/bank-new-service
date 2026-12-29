CREATE TABLE reconciliation_finding_reviews (
 finding_id BIGINT PRIMARY KEY,
 status VARCHAR(16) NOT NULL,
 reason VARCHAR(32) NULL,
 reviewed_by BIGINT NOT NULL,
 reviewed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_reconciliation_review_finding FOREIGN KEY(finding_id) REFERENCES reconciliation_findings(id),
 CONSTRAINT chk_reconciliation_review_status CHECK(
  (status='INVESTIGATING' AND reason IS NULL) OR
  (status='RESOLVED' AND reason IS NOT NULL AND reason IN ('RECHECK_MATCHED','CORRECTION_VERIFIED')) OR
  (status='DISMISSED' AND reason IS NOT NULL AND reason='TRANSIENT_OBSERVATION'))
);
CREATE TABLE reconciliation_alerts (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 run_id BIGINT NOT NULL UNIQUE,
 status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
 attempts INT NOT NULL DEFAULT 0,
 available_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 claim_token CHAR(36) NULL,
 lease_until TIMESTAMP(6) NULL,
 sent_at TIMESTAMP(6) NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_reconciliation_alert_run FOREIGN KEY(run_id) REFERENCES reconciliation_runs(id),
 CONSTRAINT chk_reconciliation_alert_status CHECK(status IN ('PENDING','SENT','FAILED')),
 CONSTRAINT chk_reconciliation_alert_attempts CHECK(attempts BETWEEN 0 AND 5)
);
CREATE INDEX idx_reconciliation_alert_due ON reconciliation_alerts(status,available_at,id);
-- Historical observations are not automatically emailed after deployment.
