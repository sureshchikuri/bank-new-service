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
@RequestMapping("/api/loans")
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.loan.repayment.enabled",havingValue="true")
public class LoanRepaymentController {
    private final LoanRepaymentService service;
    public LoanRepaymentController(LoanRepaymentService service){this.service=service;}
    @PostMapping("/{id}/installments/{number}/pay")
    public LoanRepaymentService.Receipt pay(@AuthenticationPrincipal Jwt jwt,@PathVariable("id") long id,@PathVariable("number") int number){
        long user;
        try {
            user=Long.parseLong(jwt.getSubject());
            if(user<=0)throw new NumberFormatException();
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        if(id<=0 || number<1 || number>600)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return service.repay(user,id,number,LocalDate.now(ZoneId.of("Asia/Kolkata")));
    }
}
