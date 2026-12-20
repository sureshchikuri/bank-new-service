package com.bank.auth;

import java.util.Locale;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {
    private final BankUserRepository users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    public RegistrationService(BankUserRepository users) {
        this.users = users;
    }

    @Transactional
    public Long register(String email, String password) {
        if (email == null || email.length() > 254 || !email.strip().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalArgumentException("Invalid email");
        }
        if (password == null || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Invalid password length");
        }
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(normalized)) {
            throw new IllegalArgumentException("Registration unavailable");
        }
        return users.saveAndFlush(new BankUser(normalized, encoder.encode(password))).getId();
    }
}
