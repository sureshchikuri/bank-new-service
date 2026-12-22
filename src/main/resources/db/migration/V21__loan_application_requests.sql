CREATE TABLE loan_application_requests (
    user_id BIGINT NOT NULL,
    request_key VARBINARY(128) NOT NULL,
    loan_id BIGINT NOT NULL UNIQUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(user_id,request_key),
    CONSTRAINT fk_lar_user FOREIGN KEY(user_id) REFERENCES bank_users(id),
    CONSTRAINT fk_lar_loan FOREIGN KEY(loan_id) REFERENCES loans(id),
    CONSTRAINT chk_lar_key CHECK(OCTET_LENGTH(request_key) BETWEEN 1 AND 128)
);
