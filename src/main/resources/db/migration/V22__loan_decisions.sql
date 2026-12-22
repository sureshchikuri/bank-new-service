ALTER TABLE loans
    ADD COLUMN policy_id BIGINT NULL,
    ADD COLUMN decided_by BIGINT NULL,
    ADD COLUMN decided_at TIMESTAMP NULL,
    ADD CONSTRAINT fk_loan_policy FOREIGN KEY(policy_id) REFERENCES loan_product_policies(id),
    ADD CONSTRAINT fk_loan_decider FOREIGN KEY(decided_by) REFERENCES bank_users(id),
    ADD CONSTRAINT chk_loan_decision CHECK (
        (status='APPLIED' AND policy_id IS NULL AND decided_by IS NULL AND decided_at IS NULL)
        OR (status='REJECTED' AND policy_id IS NULL AND decided_by IS NOT NULL AND decided_at IS NOT NULL)
        OR (status IN ('APPROVED','ACTIVE','CLOSED') AND policy_id IS NOT NULL AND decided_by IS NOT NULL AND decided_at IS NOT NULL)
    );
