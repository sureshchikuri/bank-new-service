-- Preserve the key and state permanently; only closed recovery payloads may be redacted.
ALTER TABLE transfer_recovery
 ADD COLUMN closed_at TIMESTAMP(6) NULL,
 ADD COLUMN redacted_at TIMESTAMP(6) NULL,
 MODIFY destination_number CHAR(12) NULL,
 MODIFY amount DECIMAL(19,2) NULL;
-- Formerly closed rows have no observed close time. Start their retention window now.
UPDATE transfer_recovery SET closed_at=CURRENT_TIMESTAMP(6) WHERE state<>'OPEN';
ALTER TABLE transfer_recovery
 ADD CONSTRAINT chk_recovery_closed CHECK(
   (state='OPEN' AND closed_at IS NULL) OR (state<>'OPEN' AND closed_at IS NOT NULL)),
 ADD CONSTRAINT chk_recovery_redacted CHECK(
   (redacted_at IS NULL AND destination_number IS NOT NULL AND amount IS NOT NULL)
   OR (redacted_at IS NOT NULL AND state<>'OPEN' AND destination_number IS NULL AND amount IS NULL));
CREATE INDEX idx_recovery_retention ON transfer_recovery(state,redacted_at,closed_at,id);

-- Only committed lifecycle transitions, never payment details or idempotency keys.
CREATE TRIGGER audit_transfer_recovery_prepare AFTER INSERT ON transfer_recovery
 FOR EACH ROW INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
 VALUES (NEW.user_id,'RECOVERY_PREPARED','TRANSFER_RECOVERY',NEW.id);
DELIMITER //
CREATE TRIGGER audit_transfer_recovery_close AFTER UPDATE ON transfer_recovery
FOR EACH ROW
BEGIN
 IF OLD.state='OPEN' AND NEW.state IN ('ACKNOWLEDGED','CANCELLED') THEN
  INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
  VALUES (NEW.user_id,CONCAT('RECOVERY_',NEW.state),'TRANSFER_RECOVERY',NEW.id);
 END IF;
END//
DELIMITER ;
