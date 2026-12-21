package com.bank.customer;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name="customers")
public class Customer {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(name="user_id",nullable=false,unique=true)
    private Long userId;
    @Column(name="full_name",nullable=false,length=150)
    private String fullName;
    @Column(name="date_of_birth",nullable=false)
    private LocalDate dateOfBirth;
    @Column(nullable=false,length=20)
    private String phone;
    @Column(nullable=false,length=500)
    private String address;
    @Column(name="pan_ciphertext",nullable=false,length=512)
    private String panCiphertext;
    @Column(name="aadhaar_ciphertext",nullable=false,length=512)
    private String aadhaarCiphertext;
    @Enumerated(EnumType.STRING)
    @Column(name="kyc_status",nullable=false,length=16)
    private KycStatus kycStatus = KycStatus.PENDING;
    @Version private long version;
    protected Customer() {}
    Customer(Long userId,String fullName,LocalDate dateOfBirth,String phone,String address,String panCiphertext,String aadhaarCiphertext) {
        this.userId=userId; this.fullName=fullName; this.dateOfBirth=dateOfBirth;
        this.phone=phone; this.address=address; this.panCiphertext=panCiphertext;
        this.aadhaarCiphertext=aadhaarCiphertext;
    }
    public Long getId(){return id;}
    public Long getUserId(){return userId;}
    public String getFullName(){return fullName;}
    public LocalDate getDateOfBirth(){return dateOfBirth;}
    public String getPhone(){return phone;}
    public String getAddress(){return address;}
    public KycStatus getKycStatus(){return kycStatus;}
    void review(KycStatus decision){
        if(kycStatus!=KycStatus.PENDING || decision==null || decision==KycStatus.PENDING)
            throw new IllegalStateException("Invalid KYC transition");
        kycStatus=decision;
    }
}
