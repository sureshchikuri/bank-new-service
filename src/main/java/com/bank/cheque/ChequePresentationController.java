package com.bank.cheque;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cheques")
public class ChequePresentationController {
    private final ChequePresentationService service;
    public ChequePresentationController(ChequePresentationService service){this.service=service;}
    @PostMapping("/{id}/present")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void present(@PathVariable long id){service.present(id);}
}
