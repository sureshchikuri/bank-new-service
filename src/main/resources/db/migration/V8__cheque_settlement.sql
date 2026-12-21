ALTER TABLE cheques
 ADD COLUMN settlement_transaction_id BIGINT NULL,
 ADD COLUMN settlement_amount DECIMAL(19,2) NULL,
 ADD CONSTRAINT fk_cheque_settlement FOREIGN KEY (settlement_transaction_id) REFERENCES transaction_requests(id),
 ADD CONSTRAINT uq_cheque_settlement UNIQUE (settlement_transaction_id),
 ADD CONSTRAINT chk_cheque_settlement CHECK (
 (status='CLEARED' AND settlement_transaction_id IS NOT NULL AND settlement_amount IS NOT NULL AND settlement_amount>0)
 OR (status<>'CLEARED' AND settlement_transaction_id IS NULL AND settlement_amount IS NULL)
 );
