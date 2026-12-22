package com.bank.loan;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/loans")
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.loan.query.enabled",havingValue="true")
public class LoanQueryController {
    private final LoanQueryService service;
    public LoanQueryController(LoanQueryService service){this.service=service;}
    @GetMapping("/{id}")
    public LoanQueryService.Summary details(@AuthenticationPrincipal Jwt jwt,@PathVariable("id") long id){
        return service.details(user(jwt,id),id);
    }
    @GetMapping("/{id}/installments")
    public List<LoanQueryService.Installment> installments(@AuthenticationPrincipal Jwt jwt,@PathVariable("id") long id){
        return service.installments(user(jwt,id),id);
    }
    private long user(Jwt jwt,long id){
        if(id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try {
            long user=Long.parseLong(jwt.getSubject());
            if(user<=0)throw new NumberFormatException();
            return user;
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    }
}
