CREATE TABLE credit_card_accounting (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 purchase_id BIGINT NULL UNIQUE,
 repayment_id BIGINT NULL UNIQUE,
 amount DECIMAL(19,2) NOT NULL,
 CONSTRAINT fk_credit_accounting_purchase FOREIGN KEY(purchase_id) REFERENCES credit_card_purchases(id),
 CONSTRAINT fk_credit_accounting_repayment FOREIGN KEY(repayment_id) REFERENCES credit_card_repayments(id),
 CONSTRAINT chk_credit_accounting_source CHECK((purchase_id IS NOT NULL AND repayment_id IS NULL AND amount>0) OR (purchase_id IS NULL AND repayment_id IS NOT NULL AND amount<0))
);
INSERT INTO credit_card_accounting(purchase_id,amount) SELECT id,amount FROM credit_card_purchases;
INSERT INTO credit_card_accounting(repayment_id,amount) SELECT id,-amount FROM credit_card_repayments;
CREATE VIEW credit_card_accounting_entries AS
 SELECT id AS journal_id, 'CARD_RECEIVABLE' AS account_code, amount AS signed_amount FROM credit_card_accounting
 UNION ALL
 SELECT id, CASE WHEN purchase_id IS NOT NULL THEN 'SIMULATED_MERCHANT_CLEARING' ELSE 'REPAYMENT_CLEARING' END, -amount FROM credit_card_accounting;
CREATE TRIGGER credit_accounting_no_update BEFORE UPDATE ON credit_card_accounting
 FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Credit accounting is append-only';
CREATE TRIGGER credit_accounting_no_delete BEFORE DELETE ON credit_card_accounting
 FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Credit accounting is append-only';
