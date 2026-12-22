CREATE TABLE audit_events (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 actor_user_id BIGINT NOT NULL,
 action_code VARCHAR(40) NOT NULL,
 resource_type VARCHAR(32) NOT NULL,
 resource_id BIGINT NOT NULL,
 occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 CONSTRAINT chk_audit_ids CHECK(actor_user_id>0 AND resource_id>0)
);
CREATE INDEX idx_audit_actor ON audit_events(actor_user_id,id);
CREATE INDEX idx_audit_resource ON audit_events(resource_type,resource_id,id);
CREATE TRIGGER audit_events_no_update BEFORE UPDATE ON audit_events
 FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Audit events are append-only';
CREATE TRIGGER audit_events_no_delete BEFORE DELETE ON audit_events
 FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Audit events are append-only';
