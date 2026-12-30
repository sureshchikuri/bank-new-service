package com.bank.account;
import com.bank.customer.*;
import java.math.BigDecimal;
import java.security.SecureRandom;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountService {
    private final BankAccountRepository accounts;
    private final CustomerRepository customers;
    private final SecureRandom random=new SecureRandom();
    public AccountService(BankAccountRepository accounts,CustomerRepository customers){
        this.accounts=accounts; this.customers=customers;
    }
    public record View(Long id,String accountNumber,BankAccount.Type type,BankAccount.Status status,BigDecimal balance) {
        @Override public String toString() { return "View[REDACTED]"; }
    }
    private View view(BankAccount a){return new View(a.getId(),a.getAccountNumber(),a.getType(),a.getStatus(),a.getBalance());}
    private Customer customer(long userId){
        return customers.findByUserId(userId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @Transactional
    public View open(long userId,BankAccount.Type type){
        var c=customer(userId);
        if(c.getKycStatus()!=KycStatus.VERIFIED) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        for(int i=0;i<10;i++){
            String number=Long.toString(100_000_000_000L+random.nextLong(900_000_000_000L));
            if(!accounts.existsByAccountNumber(number))
                return view(accounts.saveAndFlush(new BankAccount(c.getId(),number,type)));
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    }
    @Transactional(readOnly=true)
    public Page<View> list(long userId,Pageable page){
        return accounts.findByCustomerId(customer(userId).getId(),page).map(this::view);
    }
    @Transactional(readOnly=true)
    public View own(long userId,long id){
        return view(accounts.findByIdAndCustomerId(id,customer(userId).getId())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }
    @Transactional
    public View changeStatus(long id,BankAccount.Status status){
        var a=accounts.lockById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        try{a.changeStatus(status);}catch(IllegalStateException e){throw new ResponseStatusException(HttpStatus.CONFLICT);}
        return view(a);
    }
}
