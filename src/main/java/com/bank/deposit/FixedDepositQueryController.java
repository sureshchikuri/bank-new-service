package com.bank.deposit;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/fixed-deposits")
@PreAuthorize("hasRole('CUSTOMER')")
public class FixedDepositQueryController {
    private final FixedDepositQueryService service;
    public FixedDepositQueryController(FixedDepositQueryService service){this.service=service;}
    @GetMapping
    public List<FixedDepositQueryService.Deposit> list(@AuthenticationPrincipal Jwt jwt,
        @RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="50") int limit){
        return service.list(Long.parseLong(jwt.getSubject()),afterId,limit);
    }
    @GetMapping("/{id}")
    public FixedDepositQueryService.Deposit get(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){
        return service.get(Long.parseLong(jwt.getSubject()),id);
    }
}
