ALTER TABLE loans
    ADD COLUMN disbursed_on DATE NULL,
    ADD COLUMN disbursed_by BIGINT NULL,
    ADD COLUMN disbursement_transaction_id BIGINT NULL UNIQUE,
    ADD CONSTRAINT fk_loan_disburser FOREIGN KEY(disbursed_by) REFERENCES bank_users(id),
    ADD CONSTRAINT fk_loan_disbursement FOREIGN KEY(disbursement_transaction_id) REFERENCES transaction_requests(id),
    ADD CONSTRAINT chk_loan_disbursement CHECK (
        (status IN ('APPLIED','APPROVED','REJECTED') AND disbursed_on IS NULL AND disbursed_by IS NULL AND disbursement_transaction_id IS NULL)
        OR (status IN ('ACTIVE','CLOSED') AND disbursed_on IS NOT NULL AND disbursed_by IS NOT NULL AND disbursement_transaction_id IS NOT NULL)
    );
CREATE TABLE loan_installments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    loan_id BIGINT NOT NULL,
    installment_number INT NOT NULL,
    due_date DATE NOT NULL,
    principal DECIMAL(19,2) NOT NULL,
    interest DECIMAL(19,2) NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    remaining_principal DECIMAL(19,2) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    CONSTRAINT fk_installment_loan FOREIGN KEY(loan_id) REFERENCES loans(id),
    CONSTRAINT uq_loan_installment UNIQUE(loan_id,installment_number),
    CONSTRAINT chk_installment_number CHECK(installment_number BETWEEN 1 AND 600),
    CONSTRAINT chk_installment_amount CHECK(principal>0 AND interest>=0 AND amount=principal+interest AND remaining_principal>=0),
    CONSTRAINT chk_installment_status CHECK(status IN ('PENDING','OVERDUE','PAID'))
);
CREATE INDEX idx_installment_due ON loan_installments(status,due_date,id);
