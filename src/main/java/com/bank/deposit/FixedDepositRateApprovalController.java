package com.bank.deposit;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/fixed-deposit-rate-cards")
@PreAuthorize("hasRole('ADMIN')")
public class FixedDepositRateApprovalController {
    private final FixedDepositRateApprovalService service;

    public FixedDepositRateApprovalController(FixedDepositRateApprovalService service) {
        this.service = service;
    }

    @PostMapping("/{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable("id") long id) {
        if (id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid rate card ID");
        service.approve(id);
    }
}
