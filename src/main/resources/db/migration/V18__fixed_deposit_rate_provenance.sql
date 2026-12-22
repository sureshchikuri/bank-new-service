-- Existing deposits have unknown provenance; do not fabricate historical references.
ALTER TABLE fixed_deposits
    ADD COLUMN rate_card_id BIGINT NULL,
    ADD CONSTRAINT fk_fd_rate_card FOREIGN KEY (rate_card_id) REFERENCES fixed_deposit_rate_cards(id);
