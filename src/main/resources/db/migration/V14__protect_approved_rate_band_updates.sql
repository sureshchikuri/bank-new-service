DELIMITER //
CREATE TRIGGER protect_approved_rate_band_update
BEFORE UPDATE ON fixed_deposit_rate_bands
FOR EACH ROW
BEGIN
    DECLARE old_status VARCHAR(16);
    DECLARE new_status VARCHAR(16);
    SELECT approval_status INTO old_status FROM fixed_deposit_rate_cards
        WHERE id = OLD.rate_card_id FOR UPDATE;
    IF OLD.rate_card_id = NEW.rate_card_id THEN
        SET new_status = old_status;
    ELSE
        SELECT approval_status INTO new_status FROM fixed_deposit_rate_cards
            WHERE id = NEW.rate_card_id FOR UPDATE;
    END IF;
    IF old_status = 'APPROVED' OR new_status = 'APPROVED' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Approved rate band cannot be updated';
    END IF;
END//
DELIMITER ;
