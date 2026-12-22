CREATE TABLE notification_outbox (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 recipient_user_id BIGINT NOT NULL,
 event_type VARCHAR(40) NOT NULL,
 resource_id BIGINT NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
 attempts INT NOT NULL DEFAULT 0,
 available_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT uq_notification_event UNIQUE(recipient_user_id,event_type,resource_id),
 CONSTRAINT chk_notification_status CHECK(status IN ('PENDING','SENT','FAILED')),
 CONSTRAINT chk_notification_attempts CHECK(attempts>=0)
);
CREATE INDEX idx_notification_pending ON notification_outbox(status,available_at,id);
-- Request principal may be a teller; only customer principals receive this event.
CREATE TRIGGER notify_ledger_request AFTER INSERT ON transaction_requests
 FOR EACH ROW INSERT INTO notification_outbox(recipient_user_id,event_type,resource_id)
 SELECT id,'LEDGER_POSTED',NEW.id FROM bank_users WHERE id=NEW.user_id AND role='CUSTOMER';
