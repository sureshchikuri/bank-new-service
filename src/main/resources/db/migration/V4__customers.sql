CREATE TABLE customers (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL UNIQUE,
 full_name VARCHAR(150) NOT NULL,
 date_of_birth DATE NOT NULL,
 phone VARCHAR(20) NOT NULL,
 address VARCHAR(500) NOT NULL,
 pan_ciphertext VARCHAR(512) NOT NULL,
 aadhaar_ciphertext VARCHAR(512) NOT NULL,
 kyc_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
 version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT fk_customer_user FOREIGN KEY (user_id) REFERENCES bank_users(id),
 CONSTRAINT chk_kyc_status CHECK (kyc_status IN ('PENDING','VERIFIED','REJECTED'))
);
