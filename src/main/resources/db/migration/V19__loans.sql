CREATE TABLE loans (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    account_id BIGINT NOT NULL,
    loan_type VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'APPLIED',
    principal DECIMAL(19,2) NOT NULL,
    tenure_months INT NOT NULL,
    annual_rate DECIMAL(7,4) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_loan_account FOREIGN KEY (account_id) REFERENCES bank_accounts(id),
    CONSTRAINT chk_loan_type CHECK (loan_type IN ('HOME','PERSONAL','VEHICLE')),
    CONSTRAINT chk_loan_status CHECK (status IN ('APPLIED','APPROVED','REJECTED','ACTIVE','CLOSED')),
    CONSTRAINT chk_loan_principal CHECK (principal > 0),
    CONSTRAINT chk_loan_tenure CHECK (tenure_months BETWEEN 1 AND 600),
    CONSTRAINT chk_loan_rate CHECK (annual_rate IS NULL OR annual_rate BETWEEN 0 AND 100),
    CONSTRAINT chk_loan_rate_status CHECK (
        (status IN ('APPLIED','REJECTED') AND annual_rate IS NULL)
        OR (status IN ('APPROVED','ACTIVE','CLOSED') AND annual_rate IS NOT NULL)
    )
);
CREATE INDEX idx_loan_account ON loans(account_id,id);
CREATE INDEX idx_loan_status ON loans(status,id);
