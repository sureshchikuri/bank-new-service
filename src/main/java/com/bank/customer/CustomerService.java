package com.bank.customer;

import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class CustomerService {
    private final CustomerRepository customers;
    private final KycEncryption encryption;
    public CustomerService(CustomerRepository customers,KycEncryption encryption){
        this.customers=customers; this.encryption=encryption;
    }
    public record Profile(Long id,String fullName,LocalDate dateOfBirth,String phone,String address,KycStatus kycStatus) {
        @Override public String toString() { return "Profile[REDACTED]"; }
    }
    private Profile view(Customer c){
        return new Profile(c.getId(),c.getFullName(),c.getDateOfBirth(),c.getPhone(),c.getAddress(),c.getKycStatus());
    }
    @Transactional
    public Profile create(long userId,CustomerController.CreateRequest r){
        if(customers.findByUserId(userId).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return view(customers.saveAndFlush(new Customer(userId,r.fullName(),r.dateOfBirth(),r.phone(),r.address(),
            encryption.encrypt(r.pan(),userId,"pan"),encryption.encrypt(r.aadhaar(),userId,"aadhaar"))));
    }
    @Transactional(readOnly=true)
    public Profile own(long userId){
        return view(customers.findByUserId(userId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }
    @Transactional
    public Profile review(long id,KycStatus decision){
        var c=customers.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        try { c.review(decision); } catch(IllegalStateException e){throw new ResponseStatusException(HttpStatus.CONFLICT);}
        return view(c);
    }
}
