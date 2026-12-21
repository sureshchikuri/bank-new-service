DELIMITER //
CREATE TRIGGER protect_approved_rate_card_update
BEFORE UPDATE ON fixed_deposit_rate_cards
FOR EACH ROW
BEGIN
    IF OLD.approval_status = 'APPROVED' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Approved rate card cannot be updated';
    END IF;
END//
DELIMITER ;
