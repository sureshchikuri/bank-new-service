package com.bank.cheque;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cheques")
@PreAuthorize("hasRole('ADMIN')")
public class ChequeBounceController {
    private final ChequeBounceService service;
    public ChequeBounceController(ChequeBounceService service){this.service=service;}
    @PostMapping("/{id}/bounce")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void bounce(@PathVariable long id){service.bounce(id);}
}
