CREATE TABLE credit_card_purchases (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 card_id BIGINT NOT NULL,
 request_key VARBINARY(128) NOT NULL,
 amount DECIMAL(19,2) NOT NULL,
 business_date DATE NOT NULL,
 CONSTRAINT fk_credit_purchase_card FOREIGN KEY(card_id) REFERENCES bank_cards(id),
 CONSTRAINT uq_credit_purchase_request UNIQUE(card_id,request_key),
 CONSTRAINT chk_credit_purchase_amount CHECK(amount>0)
);
CREATE INDEX idx_credit_purchase_daily ON credit_card_purchases(card_id,business_date);
