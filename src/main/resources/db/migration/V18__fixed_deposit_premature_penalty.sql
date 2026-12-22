ALTER TABLE fixed_deposit_rate_cards
    ADD COLUMN premature_penalty_points DECIMAL(7,4) NULL,
    ADD CONSTRAINT chk_fd_premature_penalty CHECK
        (premature_penalty_points IS NULL OR premature_penalty_points BETWEEN 0 AND 100);
