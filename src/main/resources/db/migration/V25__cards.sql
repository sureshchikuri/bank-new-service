CREATE TABLE bank_cards (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 account_id BIGINT NOT NULL,
 card_token VARCHAR(36) NOT NULL UNIQUE,
 last_four CHAR(4) NOT NULL,
 card_type VARCHAR(10) NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'INACTIVE',
 daily_limit DECIMAL(19,2) NOT NULL,
 credit_limit DECIMAL(19,2) NOT NULL DEFAULT 0,
 outstanding DECIMAL(19,2) NOT NULL DEFAULT 0,
 pin_hash VARCHAR(100) NULL,
 failed_pin_attempts INT NOT NULL DEFAULT 0,
 version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 CONSTRAINT fk_card_account FOREIGN KEY(account_id) REFERENCES bank_accounts(id),
 CONSTRAINT chk_card_type CHECK(card_type IN ('DEBIT','CREDIT')),
 CONSTRAINT chk_card_status CHECK(status IN ('INACTIVE','ACTIVE','BLOCKED','CLOSED')),
 CONSTRAINT chk_card_limits CHECK(daily_limit>0 AND outstanding>=0 AND outstanding<=credit_limit AND
 ((card_type='DEBIT' AND credit_limit=0) OR (card_type='CREDIT' AND credit_limit>0))),
 CONSTRAINT chk_card_pin_attempts CHECK(failed_pin_attempts BETWEEN 0 AND 3)
);
CREATE INDEX idx_card_account ON bank_cards(account_id,status);
