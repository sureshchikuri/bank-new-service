CREATE TABLE credit_card_repayments (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 card_id BIGINT NOT NULL,
 request_key VARBINARY(128) NOT NULL,
 amount DECIMAL(19,2) NOT NULL,
 business_date DATE NOT NULL,
 transaction_id BIGINT NOT NULL UNIQUE,
 CONSTRAINT fk_credit_repayment_card FOREIGN KEY(card_id) REFERENCES bank_cards(id),
 CONSTRAINT fk_credit_repayment_transaction FOREIGN KEY(transaction_id) REFERENCES transaction_requests(id),
 CONSTRAINT uq_credit_repayment_request UNIQUE(card_id,request_key),
 CONSTRAINT chk_credit_repayment_amount CHECK(amount>0)
);
