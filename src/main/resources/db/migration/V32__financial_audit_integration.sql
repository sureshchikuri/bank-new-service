-- Audit within the originating transaction, including all internal ledger callers.
-- Ledger actor is the request principal, not necessarily the initiating administrator.
CREATE TRIGGER audit_ledger_request AFTER INSERT ON transaction_requests
 FOR EACH ROW INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
 VALUES (NEW.user_id,'LEDGER_POSTED','TRANSACTION',NEW.id);

CREATE TRIGGER audit_card_issuance AFTER INSERT ON card_issuance_requests
 FOR EACH ROW INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
 VALUES (NEW.admin_id,'CARD_ISSUED','CARD',NEW.card_id);
