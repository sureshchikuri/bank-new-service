package com.bank.cheque;

import java.sql.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlChequeSettlementTest {
    private long insert(Connection c,String sql,Object... args)throws SQLException{
        try(var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)){
            for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
            assertEquals(1,p.executeUpdate());
            try(var rs=p.getGeneratedKeys()){assertTrue(rs.next());return rs.getLong(1);}
        }
    }
    @Test void clearanceRequiresLedgerReferenceAndRollsBack()throws SQLException{
        String url=System.getenv("BANK_TEST_DB_URL"),user=System.getenv("BANK_TEST_DB_USER"),password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)){
            c.setAutoCommit(false);
            try{
                long owner=insert(c,"INSERT INTO bank_users(email,password_hash) VALUES (?,?)",UUID.randomUUID()+"@example.invalid","test");
                long customer=insert(c,"INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",owner);
                long account=insert(c,"INSERT INTO bank_accounts(customer_id,account_number,account_type,balance) VALUES (?,?,'SAVINGS',100.00)",customer,UUID.randomUUID().toString().substring(0,12));
                long book=insert(c,"INSERT INTO cheque_books(account_id,status,leaf_count) VALUES (?,'ISSUED',1)",account);
                long cheque=insert(c,"INSERT INTO cheques(book_id,cheque_number,status) VALUES (?,?,'PRESENTED')",book,UUID.randomUUID().toString().substring(0,20));
                try(var s=c.createStatement()){
                    assertThrows(SQLException.class,()->s.executeUpdate("UPDATE cheques SET status='CLEARED' WHERE id="+cheque));
                    Savepoint before=c.setSavepoint();
                    long tx=insert(c,"INSERT INTO transaction_requests(user_id,idempotency_key,request_hash) VALUES (?,?,?)",owner,"test","a".repeat(64));
                    assertEquals(1,s.executeUpdate("UPDATE cheques SET status='CLEARED',settlement_transaction_id="+tx+",settlement_amount=25.00 WHERE id="+cheque));
                    c.rollback(before);
                    try(var rs=s.executeQuery("SELECT status,settlement_transaction_id,settlement_amount FROM cheques WHERE id="+cheque)){
                        assertTrue(rs.next());assertEquals("PRESENTED",rs.getString(1));assertNull(rs.getObject(2));assertNull(rs.getObject(3));
                    }
                }
            }finally{c.rollback();}
        }
    }
}
