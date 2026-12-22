CREATE TABLE loan_product_policies (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    policy_version VARCHAR(80) NOT NULL UNIQUE,
    loan_type VARCHAR(16) NOT NULL,
    minimum_principal DECIMAL(19,2) NOT NULL,
    maximum_principal DECIMAL(19,2) NOT NULL,
    minimum_months INT NOT NULL,
    maximum_months INT NOT NULL,
    annual_rate DECIMAL(7,4) NOT NULL,
    effective_from DATE NOT NULL,
    effective_until_exclusive DATE NOT NULL,
    approval_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    approved_by BIGINT NULL,
    approved_at TIMESTAMP NULL,
    CONSTRAINT fk_loan_policy_approver FOREIGN KEY (approved_by) REFERENCES bank_users(id),
    CONSTRAINT chk_lp_type CHECK (loan_type IN ('HOME','PERSONAL','VEHICLE')),
    CONSTRAINT chk_lp_amount CHECK (minimum_principal > 0 AND maximum_principal >= minimum_principal),
    CONSTRAINT chk_lp_tenure CHECK (minimum_months >= 1 AND maximum_months BETWEEN minimum_months AND 600),
    CONSTRAINT chk_lp_rate CHECK (annual_rate BETWEEN 0 AND 100),
    CONSTRAINT chk_lp_dates CHECK (effective_until_exclusive > effective_from),
    CONSTRAINT chk_lp_approval CHECK (
        (approval_status='DRAFT' AND approved_by IS NULL AND approved_at IS NULL)
        OR (approval_status='APPROVED' AND approved_by IS NOT NULL AND approved_at IS NOT NULL)
    )
);
CREATE INDEX idx_lp_effective ON loan_product_policies(loan_type,approval_status,effective_from,effective_until_exclusive);
DELIMITER //
CREATE TRIGGER protect_approved_loan_policy_update
BEFORE UPDATE ON loan_product_policies FOR EACH ROW
BEGIN
    IF OLD.approval_status='APPROVED' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approved loan policy cannot be updated';
    END IF;
END//
CREATE TRIGGER protect_approved_loan_policy_delete
BEFORE DELETE ON loan_product_policies FOR EACH ROW
BEGIN
    IF OLD.approval_status='APPROVED' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approved loan policy cannot be deleted';
    END IF;
END//
DELIMITER ;
