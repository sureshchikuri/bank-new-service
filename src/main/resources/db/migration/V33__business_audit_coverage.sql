DELIMITER //
CREATE TRIGGER audit_loan_status AFTER UPDATE ON loans
FOR EACH ROW
BEGIN
 IF OLD.status='APPLIED' AND NEW.status IN ('APPROVED','REJECTED') THEN
  INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
  VALUES (NEW.decided_by,CONCAT('LOAN_',NEW.status),'LOAN',NEW.id);
 ELSEIF OLD.status='APPROVED' AND NEW.status='ACTIVE' THEN
  INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
  VALUES (NEW.disbursed_by,'LOAN_DISBURSED','LOAN',NEW.id);
 END IF;
END//
DELIMITER ;
CREATE TRIGGER audit_credit_purchase AFTER INSERT ON credit_card_purchases
FOR EACH ROW INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id)
 SELECT c.user_id,'CREDIT_PURCHASE','CREDIT_PURCHASE',NEW.id
 FROM bank_cards b JOIN bank_accounts a ON a.id=b.account_id
 JOIN customers c ON c.id=a.customer_id WHERE b.id=NEW.card_id;
