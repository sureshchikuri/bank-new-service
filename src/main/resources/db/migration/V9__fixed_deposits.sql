CREATE TABLE fixed_deposits (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    account_id BIGINT NOT NULL,
    principal DECIMAL(19,2) NOT NULL,
    annual_rate DECIMAL(7,4) NOT NULL,
    opened_on DATE NOT NULL,
    matures_on DATE NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    funding_transaction_id BIGINT NOT NULL UNIQUE,
    payout_transaction_id BIGINT UNIQUE,
    payout_amount DECIMAL(19,2),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_fd_account FOREIGN KEY (account_id) REFERENCES bank_accounts(id),
    CONSTRAINT fk_fd_funding FOREIGN KEY (funding_transaction_id) REFERENCES transaction_requests(id),
    CONSTRAINT fk_fd_payout FOREIGN KEY (payout_transaction_id) REFERENCES transaction_requests(id),
    CONSTRAINT chk_fd_principal CHECK (principal > 0),
    CONSTRAINT chk_fd_rate CHECK (annual_rate >= 0 AND annual_rate <= 100),
    CONSTRAINT chk_fd_dates CHECK (matures_on > opened_on),
    CONSTRAINT chk_fd_status CHECK (status IN ('ACTIVE','REDEEMED','CLOSED_EARLY')),
    CONSTRAINT chk_fd_payout CHECK (
        (status = 'ACTIVE' AND payout_transaction_id IS NULL AND payout_amount IS NULL)
        OR (status IN ('REDEEMED','CLOSED_EARLY') AND payout_transaction_id IS NOT NULL AND payout_amount IS NOT NULL AND payout_amount > 0 AND payout_transaction_id <> funding_transaction_id)
    )
);
CREATE INDEX idx_fd_account ON fixed_deposits(account_id);
CREATE INDEX idx_fd_maturity ON fixed_deposits(status,matures_on);
