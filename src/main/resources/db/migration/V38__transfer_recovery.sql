CREATE TABLE transfer_recovery (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 idempotency_key VARCHAR(80) NOT NULL,
 source_account_id BIGINT NOT NULL,
 destination_number CHAR(12) NOT NULL,
 amount DECIMAL(19,2) NOT NULL,
 state VARCHAR(16) NOT NULL DEFAULT 'OPEN',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT uq_transfer_recovery_key UNIQUE(user_id,idempotency_key),
 CONSTRAINT fk_recovery_user FOREIGN KEY(user_id) REFERENCES bank_users(id),
 CONSTRAINT fk_recovery_source FOREIGN KEY(source_account_id) REFERENCES bank_accounts(id),
 CONSTRAINT chk_recovery_amount CHECK(amount>0),
 CONSTRAINT chk_recovery_state CHECK(state IN ('OPEN','ACKNOWLEDGED','CANCELLED'))
);
CREATE INDEX idx_recovery_open ON transfer_recovery(user_id,state,id);
