package com.bank.fraud;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/fraud-alerts")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.fraud.review.enabled",havingValue="true")
public class FraudReviewController {
    private final FraudReviewService service;
    public FraudReviewController(FraudReviewService service){this.service=service;}
    private long actor(Jwt jwt){
        try{long id=Long.parseLong(jwt.getSubject());if(id<=0)throw new NumberFormatException();return id;}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    }
    @GetMapping
    public List<FraudReviewService.Alert> list(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="50") int limit,@RequestParam(required=false) FraudReviewService.ReviewStatus status){
        return service.list(actor(jwt),afterId,limit,status);
    }
    @PostMapping("/{id}/review")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void review(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@RequestParam FraudReviewService.Outcome outcome){
        service.review(actor(jwt),id,outcome);
    }
}
