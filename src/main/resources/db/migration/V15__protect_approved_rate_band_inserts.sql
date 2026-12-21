DELIMITER //
CREATE TRIGGER protect_approved_rate_band_insert
BEFORE INSERT ON fixed_deposit_rate_bands
FOR EACH ROW
BEGIN
    DECLARE card_status VARCHAR(16);
    SELECT approval_status INTO card_status FROM fixed_deposit_rate_cards
        WHERE id = NEW.rate_card_id FOR UPDATE;
    IF card_status = 'APPROVED' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Approved rate band cannot be inserted';
    END IF;
END//
DELIMITER ;
