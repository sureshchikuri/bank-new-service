package com.bank.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DataIntegrityViolationException;

@RestController
@RequestMapping("/api/auth")
public class RegistrationController {
    private final RegistrationService registration;
    public RegistrationController(RegistrationService registration) {
        this.registration = registration;
    }
    public record Request(@NotBlank @Email @Size(max=254) String email,
                          @NotBlank @Size(min=12,max=72) String password) {
        @Override public String toString() { return "Request[REDACTED]"; }
    }
    public record Result(String message) {}

    @PostMapping("/register")
    public ResponseEntity<Result> register(@Valid @RequestBody Request request) {
        try {
            registration.register(request.email(), request.password());
        } catch (IllegalArgumentException | DataIntegrityViolationException ex) {
            // Avoid revealing whether an email is already registered.
        }
        return ResponseEntity.accepted().body(new Result("Registration request received"));
    }
}
