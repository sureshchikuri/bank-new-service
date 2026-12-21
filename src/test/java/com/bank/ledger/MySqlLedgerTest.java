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

    @Test void rollbackRestoresBalancesAndRemovesBothPostings() throws SQLException {
        long user=user();
        long customer;
        try(var p=connection.prepareStatement("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",Statement.RETURN_GENERATED_KEYS)){
            p.setLong(1,user);p.executeUpdate();
            try(var keys=p.getGeneratedKeys()){assertTrue(keys.next());customer=keys.getLong(1);}
        }
        long source=account(customer,"100.00");
        long target=account(customer,"0.00");
        Savepoint before=connection.setSavepoint();
        request(user,"transfer");
        try(var p=connection.prepareStatement("UPDATE bank_accounts SET balance=balance+? WHERE id=?")){
            p.setBigDecimal(1,new BigDecimal("-25.00"));p.setLong(2,source);assertEquals(1,p.executeUpdate());
            p.setBigDecimal(1,new BigDecimal("25.00"));p.setLong(2,target);assertEquals(1,p.executeUpdate());
        }
        try(var p=connection.prepareStatement("INSERT INTO ledger_entries(transaction_id,posting_number,account_id,amount) SELECT id,?,?,? FROM transaction_requests WHERE user_id=? AND idempotency_key='transfer'")){
            p.setInt(1,1);p.setLong(2,source);p.setBigDecimal(3,new BigDecimal("-25.00"));p.setLong(4,user);assertEquals(1,p.executeUpdate());
            p.setInt(1,2);p.setLong(2,target);p.setBigDecimal(3,new BigDecimal("25.00"));assertEquals(1,p.executeUpdate());
        }
        connection.rollback(before);
        assertEquals(new BigDecimal("100.00"),balance(source));
        assertEquals(new BigDecimal("0.00"),balance(target));
        try(var p=connection.prepareStatement("SELECT COUNT(*) FROM ledger_entries WHERE account_id IN (?,?)")){
            p.setLong(1,source);p.setLong(2,target);
            try(var rs=p.executeQuery()){assertTrue(rs.next());assertEquals(0,rs.getInt(1));}
        }
        try(var p=connection.prepareStatement("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?")){
            p.setLong(1,user);
            try(var rs=p.executeQuery()){assertTrue(rs.next());assertEquals(0,rs.getInt(1));}
        }
    }
    private long account(long customer,String amount) throws SQLException {
        try(var p=connection.prepareStatement("INSERT INTO bank_accounts(customer_id,account_number,account_type,balance) VALUES (?,?,'SAVINGS',?)",Statement.RETURN_GENERATED_KEYS)){
            p.setLong(1,customer);p.setString(2,UUID.randomUUID().toString().replace("-","").substring(0,12));p.setBigDecimal(3,new BigDecimal(amount));p.executeUpdate();
            try(var keys=p.getGeneratedKeys()){assertTrue(keys.next());return keys.getLong(1);}
        }
    }
    private BigDecimal balance(long account) throws SQLException {
        try(var p=connection.prepareStatement("SELECT balance FROM bank_accounts WHERE id=?")){
            p.setLong(1,account);
            try(var rs=p.executeQuery()){assertTrue(rs.next());return rs.getBigDecimal(1);}
        }
    }

    @Test void concurrentDebitCannotOverdrawAccount() throws Exception {
        long owner=user();
        long customer;
        try(var p=connection.prepareStatement("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",Statement.RETURN_GENERATED_KEYS)){
            p.setLong(1,owner);p.executeUpdate();
            try(var keys=p.getGeneratedKeys()){assertTrue(keys.next());customer=keys.getLong(1);}
        }
        long account=account(customer,"100.00");
        connection.commit();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var start=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Integer> debit=()->{
            try(var c=DriverManager.getConnection(System.getenv("BANK_TEST_DB_URL"),System.getenv("BANK_TEST_DB_USER"),System.getenv("BANK_TEST_DB_PASSWORD"));
                var p=c.prepareStatement("UPDATE bank_accounts SET balance=balance-80.00 WHERE id=? AND balance>=80.00")){
                p.setLong(1,account);p.setQueryTimeout(10);
                if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("start timeout");
                return p.executeUpdate();
            }
        };
        try {
            var first=pool.submit(debit);var second=pool.submit(debit);start.countDown();
            assertEquals(1,first.get(15,java.util.concurrent.TimeUnit.SECONDS)+second.get(15,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(new BigDecimal("20.00"),balance(account));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(15,java.util.concurrent.TimeUnit.SECONDS);
            connection.rollback();
            try(var s=connection.createStatement()){
                s.executeUpdate("DELETE FROM bank_accounts WHERE id="+account);
                s.executeUpdate("DELETE FROM customers WHERE id="+customer);
                s.executeUpdate("DELETE FROM bank_users WHERE id="+owner);
            }
            connection.commit();
        }
    }
}
