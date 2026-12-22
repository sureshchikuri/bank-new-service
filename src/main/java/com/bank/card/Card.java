package com.bank.card;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name="bank_cards")
public class Card {
    public enum Type {DEBIT,CREDIT}
    public enum Status {INACTIVE,ACTIVE,BLOCKED,CLOSED}
    private static final SecureRandom RANDOM=new SecureRandom();
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="account_id",nullable=false)
    private long accountId;
    @Column(name="card_token",nullable=false,length=36,unique=true)
    private String token;
    @Column(name="last_four",nullable=false,length=4,columnDefinition="CHAR(4)")
    private String lastFour;
    @Enumerated(EnumType.STRING) @Column(name="card_type",nullable=false,length=10)
    private Type type;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16)
    private Status status;
    @Column(name="daily_limit",nullable=false,precision=19,scale=2)
    private BigDecimal dailyLimit;
    @Column(name="credit_limit",nullable=false,precision=19,scale=2)
    private BigDecimal creditLimit;
    @Column(nullable=false,precision=19,scale=2)
    private BigDecimal outstanding;
    @Column(name="pin_hash",length=100)
    private String pinHash;
    @Column(name="failed_pin_attempts",nullable=false)
    private int failedPinAttempts;
    @Version private long version;
    protected Card(){}
    public Card(long accountId,Type type,BigDecimal dailyLimit,BigDecimal creditLimit){
        if(accountId<=0 || type==null)throw new IllegalArgumentException("Account and card type required");
        this.dailyLimit=money(dailyLimit);
        this.creditLimit=money(creditLimit);
        if(this.dailyLimit.signum()<=0 || (type==Type.DEBIT && this.creditLimit.signum()!=0)
            || (type==Type.CREDIT && this.creditLimit.signum()<=0))
            throw new IllegalArgumentException("Invalid card limits");
        this.accountId=accountId;this.type=type;
        this.token=UUID.randomUUID().toString();
        this.lastFour=String.format(Locale.ROOT,"%04d",RANDOM.nextInt(10000));
        this.status=Status.INACTIVE;
        this.outstanding=new BigDecimal("0.00");
    }
    private static BigDecimal money(BigDecimal value){
        if(value==null)throw new IllegalArgumentException("Amount required");
        try {
            var amount=value.setScale(2,RoundingMode.UNNECESSARY);
            if(amount.precision()>19 || amount.signum()<0)throw new IllegalArgumentException("Invalid amount");
            return amount;
        } catch(ArithmeticException e){throw new IllegalArgumentException("Invalid amount precision",e);}
    }
    public Long getId(){return id;}
    public long getAccountId(){return accountId;}
    public String getToken(){return token;}
    public String getLastFour(){return lastFour;}
    public Type getType(){return type;}
    public Status getStatus(){return status;}
    public BigDecimal getDailyLimit(){return dailyLimit;}
    public BigDecimal getCreditLimit(){return creditLimit;}
    public BigDecimal getOutstanding(){return outstanding;}
}
