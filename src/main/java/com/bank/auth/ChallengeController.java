package com.bank.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class ChallengeController {
    private final ChallengeService challenges;
    public ChallengeController(ChallengeService challenges) { this.challenges = challenges; }
    public record EmailRequest(@NotBlank @Email @Size(max=254) String email) {
        @Override public String toString() { return "EmailRequest[REDACTED]"; }
    }
    public record VerifyRequest(@NotBlank @Email @Size(max=254) String email,
        @NotBlank @Pattern(regexp="[0-9]{8}") String code) {
        @Override public String toString() { return "VerifyRequest[REDACTED]"; }
    }
    public record ResetRequest(@NotBlank @Email @Size(max=254) String email,
        @NotBlank @Pattern(regexp="[0-9]{8}") String code,
        @NotBlank @Size(min=12,max=72) String password) {
        @Override public String toString() { return "ResetRequest[REDACTED]"; }
    }

    @PostMapping("/activation/request")
    public ResponseEntity<Void> requestActivation(@Valid @RequestBody EmailRequest request) {
        challenges.request(request.email(), ChallengeService.Purpose.ACTIVATE);
        return ResponseEntity.accepted().build();
    }
    @PostMapping("/activation/verify")
    public ResponseEntity<Void> activate(@Valid @RequestBody VerifyRequest request) {
        return result(challenges.verify(request.email(), ChallengeService.Purpose.ACTIVATE, request.code(), null));
    }
    @PostMapping("/password/request")
    public ResponseEntity<Void> requestReset(@Valid @RequestBody EmailRequest request) {
        challenges.request(request.email(), ChallengeService.Purpose.RESET);
        return ResponseEntity.accepted().build();
    }
    @PostMapping("/password/reset")
    public ResponseEntity<Void> reset(@Valid @RequestBody ResetRequest request) {
        return result(challenges.verify(request.email(), ChallengeService.Purpose.RESET, request.code(), request.password()));
    }
    private ResponseEntity<Void> result(boolean success) {
        return success ? ResponseEntity.noContent().build() : ResponseEntity.badRequest().build();
    }
}
