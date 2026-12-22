ALTER TABLE notification_outbox ADD COLUMN claim_token VARCHAR(36) NULL,
 ADD COLUMN lease_until TIMESTAMP(6) NULL,
 ADD COLUMN sent_at TIMESTAMP(6) NULL;
CREATE INDEX idx_notification_lease ON notification_outbox(status,lease_until,id);
