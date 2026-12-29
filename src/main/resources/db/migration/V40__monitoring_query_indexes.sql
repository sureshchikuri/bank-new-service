-- Support action-only and combined actor/action keyset scans without OR predicates.
CREATE INDEX idx_audit_action ON audit_events(action_code,id);
CREATE INDEX idx_audit_actor_action ON audit_events(actor_user_id,action_code,id);
