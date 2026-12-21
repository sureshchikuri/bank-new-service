CREATE TABLE cheque_books (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 account_id BIGINT NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'REQUESTED',
 leaf_count INT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_cheque_book_account FOREIGN KEY(account_id) REFERENCES bank_accounts(id),
 CONSTRAINT chk_cheque_book_status CHECK(status IN ('REQUESTED','ISSUED','REJECTED')),
 CONSTRAINT chk_cheque_leaf_count CHECK(leaf_count BETWEEN 1 AND 100)
);
CREATE TABLE cheques (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 book_id BIGINT NOT NULL,
 cheque_number VARCHAR(20) NOT NULL UNIQUE,
 status VARCHAR(16) NOT NULL DEFAULT 'UNUSED',
 version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT fk_cheque_book FOREIGN KEY(book_id) REFERENCES cheque_books(id),
 CONSTRAINT chk_cheque_status CHECK(status IN ('UNUSED','PRESENTED','STOPPED','CLEARED','BOUNCED'))
);
CREATE INDEX idx_cheque_books_account ON cheque_books(account_id);
CREATE INDEX idx_cheques_book ON cheques(book_id);
