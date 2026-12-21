ALTER TABLE fixed_deposit_rate_cards
    ADD COLUMN approval_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN approved_by BIGINT NULL,
    ADD COLUMN approved_at TIMESTAMP NULL,
    ADD CONSTRAINT fk_fd_card_approver FOREIGN KEY (approved_by) REFERENCES bank_users(id),
    ADD CONSTRAINT chk_fd_card_approval CHECK (
        (approval_status = 'DRAFT' AND approved_by IS NULL AND approved_at IS NULL)
        OR (approval_status = 'APPROVED' AND approved_by IS NOT NULL AND approved_at IS NOT NULL)
    );

CREATE INDEX idx_fd_card_approval_effective
    ON fixed_deposit_rate_cards(approval_status, effective_from, effective_until_exclusive);
