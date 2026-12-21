package com.bank.cheque;

import com.bank.account.BankAccount;
import com.bank.account.BankAccountRepository;
import com.bank.customer.CustomerRepository;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class ChequeBookService {
    private final BankAccountRepository accounts;
    private final CustomerRepository customers;
    private final JdbcTemplate jdbc;
    public ChequeBookService(BankAccountRepository accounts,CustomerRepository customers,JdbcTemplate jdbc){
        this.accounts=accounts;this.customers=customers;this.jdbc=jdbc;
    }
    @Transactional
    public long request(long userId,long accountId,int leaves){
        if(leaves<1 || leaves>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var customer=customers.findByUserId(userId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        var account=accounts.lockById(accountId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(!account.getCustomerId().equals(customer.getId()))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(account.getStatus()!=BankAccount.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.CONFLICT);
        var keys=new GeneratedKeyHolder();
        jdbc.update(c->{
            var p=c.prepareStatement("INSERT INTO cheque_books(account_id,leaf_count) VALUES (?,?)",java.sql.Statement.RETURN_GENERATED_KEYS);
            p.setLong(1,accountId);p.setInt(2,leaves);return p;
        },keys);
        return java.util.Objects.requireNonNull(keys.getKey()).longValue();
    }
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void issue(long bookId){
        var rows=jdbc.query("SELECT account_id,leaf_count,status FROM cheque_books WHERE id=? FOR UPDATE",
            (rs,n)->new Book(rs.getLong(1),rs.getInt(2),rs.getString(3)),bookId);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var book=rows.getFirst();
        if(!"REQUESTED".equals(book.status()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        var account=accounts.lockById(book.accountId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(account.getStatus()!=BankAccount.Status.ACTIVE)throw new ResponseStatusException(HttpStatus.CONFLICT);
        for(int i=0;i<book.leaves();i++){
            String number=UUID.randomUUID().toString().replace("-","").substring(0,20);
            jdbc.update("INSERT INTO cheques(book_id,cheque_number) VALUES (?,?)",bookId,number);
        }
        jdbc.update("UPDATE cheque_books SET status='ISSUED' WHERE id=?",bookId);
    }
    private record Book(long accountId,int leaves,String status){}

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void reject(long bookId){
        int changed=jdbc.update("UPDATE cheque_books SET status='REJECTED' WHERE id=? AND status='REQUESTED'",bookId);
        if(changed==0){
            if(jdbc.queryForObject("SELECT COUNT(*) FROM cheque_books WHERE id=?",Long.class,bookId)==0)
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }
    public record BookStatus(long id,long accountId,int leaves,String status){}
    @Transactional(readOnly=true)
    public java.util.List<BookStatus> list(long userId){
        return jdbc.query("SELECT b.id,b.account_id,b.leaf_count,b.status FROM cheque_books b JOIN bank_accounts a ON a.id=b.account_id JOIN customers c ON c.id=a.customer_id WHERE c.user_id=? ORDER BY b.id DESC",
            (rs,n)->new BookStatus(rs.getLong(1),rs.getLong(2),rs.getInt(3),rs.getString(4)),userId);
    }
}
