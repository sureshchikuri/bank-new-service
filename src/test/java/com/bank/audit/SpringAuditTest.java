package com.bank.audit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringAuditTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringAuditTest {
    @Configuration @EnableAutoConfiguration @Import(AuditService.class)
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired AuditService audit;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Test void mandatoryTransactionRollbackAndImmutability(){
        long actor=java.util.concurrent.ThreadLocalRandom.current().nextLong(1,Long.MAX_VALUE);
        var tx=new TransactionTemplate(manager);
        assertThrows(IllegalTransactionStateException.class,()->audit.record(actor,AuditService.Action.LEDGER_POSTED,AuditService.Resource.TRANSACTION,1));
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
            audit.record(actor,AuditService.Action.LEDGER_POSTED,AuditService.Resource.TRANSACTION,1);
            throw new IllegalStateException("rollback");
        }));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=?",Long.class,actor));
        tx.executeWithoutResult(s->audit.record(actor,AuditService.Action.LEDGER_POSTED,AuditService.Resource.TRANSACTION,1));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=?",Long.class,actor));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE audit_events SET resource_id=2 WHERE actor_user_id=?",actor));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM audit_events WHERE actor_user_id=?",actor));
        // Immutable fixture remains in disposable database.
    }
}
