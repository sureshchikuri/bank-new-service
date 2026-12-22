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
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final String dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());

    public LoginService(BankUserRepository users, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.users = users;
        this.jdbc = jdbc;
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
            audit(account, account.isLocked(now) ? "LOGIN_LOCKED" : "LOGIN_FAILED");
            throw new BadCredentialsException("Invalid credentials");
        }
        account.clearFailures();
        audit(account, "LOGIN_SUCCEEDED");
        return new Identity(account.getId(), account.getRole());
    }

    private void audit(BankUser account, String action) {
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_code,resource_type,resource_id) VALUES (?,?,'USER',?)", account.getId(), action, account.getId());
    }

    public record Identity(Long userId, String role) {}
}
