CREATE TABLE fixed_deposit_opening_requests (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    request_key VARBINARY(128) NOT NULL,
    account_id BIGINT NOT NULL,
    principal DECIMAL(19,2) NOT NULL,
    tenure_days INT NOT NULL,
    fixed_deposit_id BIGINT UNIQUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_fd_open_request UNIQUE (user_id, request_key),
    CONSTRAINT fk_fd_open_user FOREIGN KEY (user_id) REFERENCES bank_users(id),
    CONSTRAINT fk_fd_open_account FOREIGN KEY (account_id) REFERENCES bank_accounts(id),
    CONSTRAINT fk_fd_open_deposit FOREIGN KEY (fixed_deposit_id) REFERENCES fixed_deposits(id),
    CONSTRAINT chk_fd_open_key CHECK (OCTET_LENGTH(request_key) BETWEEN 1 AND 128),
    CONSTRAINT chk_fd_open_principal CHECK (principal > 0),
    CONSTRAINT chk_fd_open_tenure CHECK (tenure_days > 0)
);
