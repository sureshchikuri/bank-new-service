CREATE TABLE auth_challenges (
 user_id BIGINT NOT NULL PRIMARY KEY,
 purpose VARCHAR(16) NOT NULL,
 code_hash VARCHAR(100) NOT NULL,
 expires_at TIMESTAMP(6) NOT NULL,
 issued_at TIMESTAMP(6) NOT NULL,
 attempts INT NOT NULL DEFAULT 0,
 CONSTRAINT fk_challenge_user FOREIGN KEY (user_id) REFERENCES bank_users(id)
);
