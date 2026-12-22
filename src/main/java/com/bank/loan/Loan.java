package com.bank.loan;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

@Entity
@Table(name="loans")
public class Loan {
    public enum Type { HOME, PERSONAL, VEHICLE }
    public enum Status { APPLIED, APPROVED, REJECTED, ACTIVE, CLOSED }
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @Column(name="account_id",nullable=false) private Long accountId;
    @Enumerated(EnumType.STRING) @Column(name="loan_type",nullable=false,length=16) private Type type;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private Status status=Status.APPLIED;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal principal;
    @Column(name="tenure_months",nullable=false) private int tenureMonths;
    @Column(name="annual_rate",precision=7,scale=4) private BigDecimal annualRate;
    @Version private long version;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt=Instant.now();
    protected Loan(){}
    public Loan(long accountId,Type type,BigDecimal principal,int tenureMonths){
        if(accountId<=0 || type==null || principal==null || principal.signum()<=0 ||
                tenureMonths<1 || tenureMonths>600)
            throw new IllegalArgumentException("Invalid loan application");
        try {principal=principal.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new IllegalArgumentException("Invalid principal scale",e);}
        if(principal.precision()>19)throw new IllegalArgumentException("Principal outside storage range");
        this.accountId=accountId;this.type=type;this.principal=principal;this.tenureMonths=tenureMonths;
    }
    public Long getId(){return id;}
    public Long getAccountId(){return accountId;}
    public Type getType(){return type;}
    public Status getStatus(){return status;}
    public BigDecimal getPrincipal(){return principal;}
    public int getTenureMonths(){return tenureMonths;}
    public BigDecimal getAnnualRate(){return annualRate;}
    // Approval must be invoked only by a future authorized policy-backed service.
    void approve(BigDecimal rate){
        requireApplied();
        if(rate==null || rate.signum()<0 || rate.compareTo(BigDecimal.valueOf(100))>0 ||
                rate.stripTrailingZeros().scale()>4)
            throw new IllegalArgumentException("Invalid approved rate");
        annualRate=rate.setScale(4,RoundingMode.UNNECESSARY);
        status=Status.APPROVED;
    }
    void reject(){requireApplied();status=Status.REJECTED;}
    private void requireApplied(){
        if(status!=Status.APPLIED)throw new IllegalStateException("Loan already decided");
    }
}
