package com.bank.deposit;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/fixed-deposits")
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.fixed-deposit.premature-closure.enabled",havingValue="true")
public class FixedDepositPrematureClosureController {
    private final FixedDepositPrematureClosureService closure;
    public FixedDepositPrematureClosureController(FixedDepositPrematureClosureService closure){
        this.closure=closure;
    }
    @PostMapping("/{id}/premature-closure")
    public FixedDepositPrematureClosureService.Receipt close(@AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") long id){
        return closure.close(owner(jwt,id),id,LocalDate.now(ZoneId.of("Asia/Kolkata")));
    }

    @GetMapping("/{id}/closure-preview")
    public FixedDepositPrematureClosureService.Preview preview(@AuthenticationPrincipal Jwt jwt,
            @PathVariable("id") long id){
        return closure.preview(owner(jwt,id),id,LocalDate.now(ZoneId.of("Asia/Kolkata")));
    }

    private long owner(Jwt jwt, long id){
        long userId;
        try {
            userId=Long.parseLong(jwt.getSubject());
            if(userId<=0)throw new NumberFormatException();
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        if(id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return userId;
    }
}
