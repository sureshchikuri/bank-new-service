CREATE TABLE fixed_deposit_rate_cards (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    policy_version VARCHAR(80) NOT NULL UNIQUE,
    effective_from DATE NOT NULL,
    effective_until_exclusive DATE NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_fd_card_dates CHECK (effective_until_exclusive > effective_from)
);

CREATE TABLE fixed_deposit_rate_bands (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    rate_card_id BIGINT NOT NULL,
    minimum_days INT NOT NULL,
    maximum_days INT NOT NULL,
    annual_rate DECIMAL(7,4) NOT NULL,
    CONSTRAINT fk_fd_band_card FOREIGN KEY (rate_card_id) REFERENCES fixed_deposit_rate_cards(id),
    CONSTRAINT uq_fd_band_start UNIQUE (rate_card_id, minimum_days),
    CONSTRAINT chk_fd_band_days CHECK (minimum_days >= 7 AND maximum_days >= minimum_days),
    CONSTRAINT chk_fd_band_rate CHECK (annual_rate >= 0 AND annual_rate <= 100)
);

CREATE INDEX idx_fd_card_effective ON fixed_deposit_rate_cards(effective_from, effective_until_exclusive);

ALTER TABLE fixed_deposits ADD COLUMN rate_card_id BIGINT NULL,
    ADD CONSTRAINT fk_fd_contract_card FOREIGN KEY (rate_card_id) REFERENCES fixed_deposit_rate_cards(id);
