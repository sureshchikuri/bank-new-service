package com.bank.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AccountController {
    private final AccountService service;
    public AccountController(AccountService service){this.service=service;}
    public record OpenRequest(@NotNull BankAccount.Type type){}
    public record StatusRequest(@NotNull BankAccount.Status status){}
    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CUSTOMER')")
    public AccountService.View open(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody OpenRequest request){
        return service.open(Long.parseLong(jwt.getSubject()),request.type());
    }
    @GetMapping("/accounts")
    @PreAuthorize("hasRole('CUSTOMER')")
    public Page<AccountService.View> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return service.list(Long.parseLong(jwt.getSubject()),PageRequest.of(Math.max(0,page),Math.max(1,Math.min(100,size)),Sort.by("id")));
    }
    @GetMapping("/accounts/{id}")
    @PreAuthorize("hasRole('CUSTOMER')")
    public AccountService.View own(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){
        return service.own(Long.parseLong(jwt.getSubject()),id);
    }
    @PatchMapping("/admin/accounts/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public AccountService.View status(@PathVariable long id,@Valid @RequestBody StatusRequest request){
        return service.changeStatus(id,request.status());
    }
}
