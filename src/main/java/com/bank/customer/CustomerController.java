package com.bank.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class CustomerController {
    private final CustomerService service;
    public CustomerController(CustomerService service){this.service=service;}
    public record CreateRequest(@NotBlank @Size(max=150) String fullName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Pattern(regexp="[+]?[0-9]{10,15}") String phone,
        @NotBlank @Size(max=500) String address,
        @NotBlank @Pattern(regexp="[A-Z]{5}[0-9]{4}[A-Z]") String pan,
        @NotBlank @Pattern(regexp="[2-9][0-9]{11}") String aadhaar) {
        @Override public String toString() { return "CreateRequest[REDACTED]"; }
    }
    public record ReviewRequest(@NotNull KycStatus decision){}
    @PostMapping("/customers/me")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CUSTOMER')")
    public CustomerService.Profile create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CreateRequest request){
        return service.create(Long.parseLong(jwt.getSubject()),request);
    }
    @GetMapping("/customers/me")
    @PreAuthorize("hasRole('CUSTOMER')")
    public CustomerService.Profile own(@AuthenticationPrincipal Jwt jwt){
        return service.own(Long.parseLong(jwt.getSubject()));
    }
    @PostMapping("/admin/customers/{id}/kyc")
    @PreAuthorize("hasRole('ADMIN')")
    public CustomerService.Profile review(@PathVariable long id,@Valid @RequestBody ReviewRequest request){
        return service.review(id,request.decision());
    }
}
