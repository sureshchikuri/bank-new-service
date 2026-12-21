package com.bank.deposit;

import java.sql.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlFixedDepositOwnershipTest {
    @Test void queriesIsolateCustomersAndRespectCursor() throws SQLException {
        String url=System.getenv("BANK_TEST_DB_URL"), user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)){
            c.setAutoCommit(false);
            try{
                long a=owner(c), b=owner(c);
                long first=deposit(c,a), second=deposit(c,a), other=deposit(c,b);
                var service=new FixedDepositQueryService(new JdbcTemplate(new SingleConnectionDataSource(c,true)));
                assertEquals(java.util.List.of(first,second),service.list(a,0,100).stream()
                    .map(FixedDepositQueryService.Deposit::id).toList());
                assertEquals(java.util.List.of(second),service.list(a,first,1).stream()
                    .map(FixedDepositQueryService.Deposit::id).toList());
                assertEquals(other,service.get(b,other).id());
                assertEquals(first,service.get(a,first).id());
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.get(a,other)).getStatusCode().value());
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.get(b,first)).getStatusCode().value());
            }finally{c.rollback();}
        }
    }
    private long owner(Connection c)throws SQLException{
        return insert(c,"INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",UUID.randomUUID()+"@example.invalid","test");
    }
    private long deposit(Connection c,long owner)throws SQLException{
        long customer;
        try(var p=c.prepareStatement("SELECT id FROM customers WHERE user_id=?")){
            p.setLong(1,owner);
            try(var rs=p.executeQuery()){
                customer=rs.next()?rs.getLong(1):0;
            }
        }
        if(customer==0)customer=insert(c,"INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",owner);
        long account=insert(c,"INSERT INTO bank_accounts(customer_id,account_number,account_type,balance) VALUES (?,?,'SAVINGS',100.00)",customer,UUID.randomUUID().toString().replace("-","").substring(0,12));
        long tx=insert(c,"INSERT INTO transaction_requests(user_id,idempotency_key,request_hash) VALUES (?,?,?)",owner,UUID.randomUUID().toString(),"a".repeat(64));
        return insert(c,"INSERT INTO fixed_deposits(account_id,principal,annual_rate,opened_on,matures_on,funding_transaction_id) VALUES (?,25.00,5.0000,'2026-01-01','2027-01-01',?)",account,tx);
    }
    private long insert(Connection c,String sql,Object... args)throws SQLException{
        try(var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)){
            for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
            assertEquals(1,p.executeUpdate());
            try(var rs=p.getGeneratedKeys()){assertTrue(rs.next());return rs.getLong(1);}
        }
    }
}
