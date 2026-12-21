package com.bank.ledger;

import java.sql.*;
import java.math.BigDecimal;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlLedgerTest {
    private Connection connection;
    @BeforeEach void setup() throws SQLException {
        String url=System.getenv("BANK_TEST_DB_URL");
        String user=System.getenv("BANK_TEST_DB_USER");
        String password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        connection=DriverManager.getConnection(url,user,password);
        connection.setAutoCommit(false);
    }
    @AfterEach void cleanup() throws SQLException {
        if(connection!=null) {try {connection.rollback();} finally {connection.close();}}
    }
    private long user() throws SQLException {
        try(var p=connection.prepareStatement("INSERT INTO bank_users(email,password_hash) VALUES (?,?)",Statement.RETURN_GENERATED_KEYS)){
            p.setString(1,UUID.randomUUID()+"@example.invalid");p.setString(2,"test-only");p.executeUpdate();
            try(var keys=p.getGeneratedKeys()){assertTrue(keys.next());return keys.getLong(1);}
        }
    }
    private void request(long user,String key) throws SQLException {
        try(var p=connection.prepareStatement("INSERT INTO transaction_requests(user_id,idempotency_key,request_hash) VALUES (?,?,?)")){
            p.setLong(1,user);p.setString(2,key);p.setString(3,"a".repeat(64));p.executeUpdate();
        }
    }
    @Test void duplicateRequestRejectedByDatabase() throws SQLException {
        long user=user();request(user,"same-key");
        var error=assertThrows(SQLException.class,()->request(user,"same-key"));
        assertTrue(error.getSQLState().startsWith("23"));
    }
    @Test void rollbackRemovesRequest() throws SQLException {
        long user=user();
        Savepoint before=connection.setSavepoint();
        request(user,"rollback-key");
        connection.rollback(before);
        try(var p=connection.prepareStatement("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?")){
            p.setLong(1,user);
            try(var rs=p.executeQuery()){assertTrue(rs.next());assertEquals(0,rs.getInt(1));}
        }
    }
}
