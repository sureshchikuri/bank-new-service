package com.bank.loan;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/loans")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.loan.decision.enabled",havingValue="true")
public class LoanDecisionController {
    private final LoanDecisionService decisions;
    public LoanDecisionController(LoanDecisionService decisions){this.decisions=decisions;}
    @PostMapping("/{id}/approve")
    public LoanDecisionService.Decision approve(@AuthenticationPrincipal Jwt jwt,@PathVariable("id") long id){
        return decide(jwt,id,true);
    }
    @PostMapping("/{id}/reject")
    public LoanDecisionService.Decision reject(@AuthenticationPrincipal Jwt jwt,@PathVariable("id") long id){
        return decide(jwt,id,false);
    }
    private LoanDecisionService.Decision decide(Jwt jwt,long id,boolean approve){
        long admin;
        try {
            admin=Long.parseLong(jwt.getSubject());
            if(admin<=0)throw new NumberFormatException();
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        if(id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return decisions.decide(admin,id,approve,LocalDate.now(ZoneId.of("Asia/Kolkata")));
    }
}
