package com.bank.audit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    public AuditService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public enum Action {LEDGER_POSTED,CARD_ISSUED,CARD_ACTIVATED,CARD_BLOCKED,CARD_RESET_AUTHORIZED,LOAN_DECIDED}
    public enum Resource {TRANSACTION,CARD,LOAN}
    // Only committed business actions; failures need a separate security-event pipeline.
    // Typed metadata only: never store PINs, tokens, credentials or KYC payloads.
    @Transactional(propagation=Propagation.MANDATORY)
    public void record(long actor,Action action,Resource resource,long id){
        if(actor<=0 || id<=0 || action==null || resource==null)
            throw new IllegalArgumentException("Invalid audit event");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id) VALUES (?,?,?,?)",
            actor,action.name(),resource.name(),id);
    }
}
