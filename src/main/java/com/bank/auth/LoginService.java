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

    @Transactional(readOnly = true)
    public Identity authenticate(String email, String password) {
        if (email == null || email.length() > 254 || password == null ||
                password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadCredentialsException("Invalid credentials");
        }
        var user = users.findByEmail(email.strip().toLowerCase(Locale.ROOT));
        boolean matches = encoder.matches(password, user.map(BankUser::getPasswordHash).orElse(dummyHash));
        if (!matches || user.isEmpty() || !user.get().isEnabled()) {
            throw new BadCredentialsException("Invalid credentials");
        }
        var account = user.get();
        return new Identity(account.getId(), account.getRole());
    }

    public record Identity(Long userId, String role) {}
}
