package com.bank.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class LoginController {
    private final LoginService login;
    private final TokenService tokens;
    public LoginController(LoginService login, TokenService tokens) {
        this.login = login;
        this.tokens = tokens;
    }
    public record Request(@NotBlank @Email @Size(max=254) String email,
                          @NotBlank @Size(max=72) String password) {
        @Override public String toString() { return "Request[REDACTED]"; }
    }
    public record Result(String accessToken, String tokenType, long expiresIn) {
        @Override public String toString() { return "Result[REDACTED]"; }
    }
    @PostMapping("/login")
    public ResponseEntity<Result> authenticate(@Valid @RequestBody Request request) {
        try {
            var identity = login.authenticate(request.email(), request.password());
            return ResponseEntity.ok().header("Cache-Control", "no-store")
                .body(new Result(tokens.issue(identity), "Bearer", 900));
        } catch (BadCredentialsException ex) {
            return ResponseEntity.status(401).build();
        }
    }
}
