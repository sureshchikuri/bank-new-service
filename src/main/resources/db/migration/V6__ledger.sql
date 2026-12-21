CREATE TABLE transaction_requests (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL,
 idempotency_key VARCHAR(80) NOT NULL,
 request_hash CHAR(64) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT uq_transaction_request UNIQUE(user_id,idempotency_key),
 CONSTRAINT fk_transaction_user FOREIGN KEY(user_id) REFERENCES bank_users(id)
);
CREATE TABLE ledger_entries (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 transaction_id BIGINT NOT NULL,
 posting_number INT NOT NULL,
 account_id BIGINT NULL,
 amount DECIMAL(19,2) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_ledger_transaction FOREIGN KEY(transaction_id) REFERENCES transaction_requests(id),
 CONSTRAINT fk_ledger_account FOREIGN KEY(account_id) REFERENCES bank_accounts(id),
 CONSTRAINT uq_ledger_posting UNIQUE(transaction_id,posting_number),
 CONSTRAINT chk_ledger_amount CHECK(amount <> 0),
 CONSTRAINT chk_posting_number CHECK(posting_number IN (1,2))
);
CREATE INDEX idx_ledger_statement ON ledger_entries(account_id,created_at,id);
