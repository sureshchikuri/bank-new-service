CREATE TABLE bank_accounts (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 customer_id BIGINT NOT NULL,
 account_number VARCHAR(12) NOT NULL UNIQUE,
 account_type VARCHAR(16) NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
 balance DECIMAL(19,2) NOT NULL DEFAULT 0.00,
 version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_account_customer FOREIGN KEY (customer_id) REFERENCES customers(id),
 CONSTRAINT chk_account_balance CHECK (balance >= 0),
 CONSTRAINT chk_account_type CHECK (account_type IN ('SAVINGS','CURRENT')),
 CONSTRAINT chk_account_status CHECK (status IN ('ACTIVE','FROZEN','CLOSED'))
);
CREATE INDEX idx_accounts_customer ON bank_accounts(customer_id);
