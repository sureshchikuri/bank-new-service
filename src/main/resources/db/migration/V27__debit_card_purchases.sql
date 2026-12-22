CREATE TABLE debit_card_purchases (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 card_id BIGINT NOT NULL,
 request_key VARBINARY(128) NOT NULL,
 amount DECIMAL(19,2) NOT NULL,
 business_date DATE NOT NULL,
 transaction_id BIGINT NOT NULL UNIQUE,
 CONSTRAINT fk_debit_purchase_card FOREIGN KEY(card_id) REFERENCES bank_cards(id),
 CONSTRAINT fk_debit_purchase_transaction FOREIGN KEY(transaction_id) REFERENCES transaction_requests(id),
 CONSTRAINT uq_debit_purchase_request UNIQUE(card_id,request_key),
 CONSTRAINT chk_debit_purchase_amount CHECK(amount>0)
);
CREATE INDEX idx_debit_purchase_daily ON debit_card_purchases(card_id,business_date);
