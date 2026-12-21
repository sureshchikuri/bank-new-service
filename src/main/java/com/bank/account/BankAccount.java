package com.bank.account;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name="bank_accounts")
public class BankAccount {
    public enum Type { SAVINGS, CURRENT }
    public enum Status { ACTIVE, FROZEN, CLOSED }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="customer_id",nullable=false) private Long customerId;
    @Column(name="account_number",nullable=false,unique=true,length=12) private String accountNumber;
    @Enumerated(EnumType.STRING) @Column(name="account_type",nullable=false,length=16) private Type type;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private Status status=Status.ACTIVE;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal balance=new BigDecimal("0.00");
    @Version private long version;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt=Instant.now();
    protected BankAccount(){}
    BankAccount(Long customerId,String number,Type type){
        this.customerId=customerId; this.accountNumber=number; this.type=type;
    }
    public Long getId(){return id;}
    public Long getCustomerId(){return customerId;}
    public String getAccountNumber(){return accountNumber;}
    public Type getType(){return type;}
    public Status getStatus(){return status;}
    public BigDecimal getBalance(){return balance;}
    public void post(BigDecimal amount){
        if(status!=Status.ACTIVE || amount==null || amount.signum()==0)
            throw new IllegalStateException("Posting unavailable");
        BigDecimal next=balance.add(amount).setScale(2,java.math.RoundingMode.UNNECESSARY);
        if(next.signum()<0 || next.precision()>19)
            throw new IllegalStateException("Balance outside permitted range");
        balance=next;
    }
    void changeStatus(Status next){
        if(next==null || status==Status.CLOSED || (next==Status.CLOSED && balance.signum()!=0))
            throw new IllegalStateException("Invalid account status transition");
        status=next;
    }
}
