ALTER TABLE fraud_alerts ADD COLUMN review_status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
 ADD COLUMN reviewed_by BIGINT NULL, ADD COLUMN reviewed_at TIMESTAMP(6) NULL,
 ADD CONSTRAINT chk_fraud_review CHECK((review_status='OPEN' AND reviewed_by IS NULL AND reviewed_at IS NULL) OR (review_status IN ('DISMISSED','ESCALATED') AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL));
CREATE INDEX idx_fraud_review ON fraud_alerts(review_status,id);
CREATE TABLE fraud_scan_state (id INT PRIMARY KEY, last_posting_id BIGINT NOT NULL DEFAULT 0);
INSERT INTO fraud_scan_state(id,last_posting_id) VALUES (1,0);
