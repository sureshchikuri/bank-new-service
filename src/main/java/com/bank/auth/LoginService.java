package com.bank.auth;

import java.util.Locale;
import java.nio.charset.StandardCharsets;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginService {
    private final BankUserRepository users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final String dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());

    public LoginService(BankUserRepository users) {
        this.users = users;
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public Identity authenticate(String email, String password) {
        if (email == null || email.length() > 254 || password == null ||
                password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadCredentialsException("Invalid credentials");
        }
        var user = users.lockByEmail(email.strip().toLowerCase(Locale.ROOT));
        boolean matches = encoder.matches(password, user.map(BankUser::getPasswordHash).orElse(dummyHash));
        var now = java.time.Instant.now();
        if (user.isEmpty() || !user.get().isEnabled() || user.get().isLocked(now)) {
            throw new BadCredentialsException("Invalid credentials");
        }
        var account = user.get();
        if (!matches) {
            account.recordFailure(now);
            throw new BadCredentialsException("Invalid credentials");
        }
        account.clearFailures();
        return new Identity(account.getId(), account.getRole());
    }

    public record Identity(Long userId, String role) {}
}
