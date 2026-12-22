CREATE TABLE card_issuance_requests (
 admin_id BIGINT NOT NULL,
 request_key VARBINARY(128) NOT NULL,
 card_id BIGINT NOT NULL UNIQUE,
 PRIMARY KEY(admin_id,request_key),
 FOREIGN KEY(admin_id) REFERENCES bank_users(id),
 FOREIGN KEY(card_id) REFERENCES bank_cards(id)
);
