ALTER TABLE loan_installments
    ADD COLUMN paid_on DATE NULL,
    ADD COLUMN payment_transaction_id BIGINT NULL UNIQUE,
    ADD CONSTRAINT fk_installment_payment FOREIGN KEY(payment_transaction_id) REFERENCES transaction_requests(id),
    ADD CONSTRAINT chk_installment_payment CHECK (
        (status='PAID' AND paid_on IS NOT NULL AND payment_transaction_id IS NOT NULL)
        OR (status IN ('PENDING','OVERDUE') AND paid_on IS NULL AND payment_transaction_id IS NULL)
    );
ALTER TABLE loans ADD COLUMN closed_on DATE NULL,
    ADD CONSTRAINT chk_loan_closed CHECK (
        (status='CLOSED' AND closed_on IS NOT NULL)
        OR (status<>'CLOSED' AND closed_on IS NULL)
    );
