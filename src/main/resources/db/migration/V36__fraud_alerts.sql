CREATE TABLE fraud_alerts (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 transaction_id BIGINT NOT NULL,
 account_id BIGINT NOT NULL,
 rule_code VARCHAR(32) NOT NULL,
 observed_amount DECIMAL(19,2) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT uq_fraud_rule UNIQUE(transaction_id,account_id,rule_code),
 CONSTRAINT chk_fraud_amount CHECK(observed_amount>0)
);
CREATE INDEX idx_fraud_account ON fraud_alerts(account_id,id);
CREATE INDEX idx_ledger_fraud_scan ON ledger_entries(account_id,created_at,id);
