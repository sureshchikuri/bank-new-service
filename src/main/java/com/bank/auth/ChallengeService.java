package com.bank.auth;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChallengeService {
    private final BankUserRepository users;
    private final AuthChallengeRepository challenges;
    private final ObjectProvider<JavaMailSender> mail;
    private final String sender;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);

    public ChallengeService(BankUserRepository users, AuthChallengeRepository challenges,
            ObjectProvider<JavaMailSender> mail, @Value("${BANK_MAIL_FROM:}") String sender) {
        this.users = users;
        this.challenges = challenges;
        this.mail = mail;
        this.sender = sender;
    }

    public enum Purpose { ACTIVATE, RESET }

    @Transactional
    public void request(String email, Purpose purpose) {
        var user = users.lockByEmail(email.strip().toLowerCase(Locale.ROOT)).orElse(null);
        if (user == null || user.isEnabled() != (purpose == Purpose.RESET)) return;
        Instant now = Instant.now();
        var challenge = challenges.findById(user.getId()).orElseGet(AuthChallenge::new);
        if (challenge.issuedAt != null && challenge.issuedAt.plusSeconds(60).isAfter(now)) return;
        String code = String.format(Locale.ROOT, "%08d", random.nextInt(100_000_000));
        challenge.userId = user.getId();
        challenge.purpose = purpose.name();
        challenge.codeHash = encoder.encode(code);
        challenge.issuedAt = now;
        challenge.expiresAt = now.plusSeconds(600);
        challenge.attempts = 0;
        challenges.saveAndFlush(challenge);
        var message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(user.getEmail());
        message.setSubject("Bank verification code");
        message.setText("Your " + purpose.name() + " verification code is " + code
            + ". It expires in 10 minutes. Do not share it.");
        mail.getObject().send(message);
    }

    @Transactional
    public boolean verify(String email, Purpose purpose, String code, String newPassword) {
        if (code == null || !code.matches("[0-9]{8}")) return false;
        if (purpose == Purpose.RESET && (newPassword == null || newPassword.length() < 12
                || newPassword.getBytes(StandardCharsets.UTF_8).length > 72)) return false;
        var user = users.lockByEmail(email.strip().toLowerCase(Locale.ROOT)).orElse(null);
        if (user == null || user.isEnabled() != (purpose == Purpose.RESET)) return false;
        var challenge = challenges.findById(user.getId()).orElse(null);
        if (challenge == null || !purpose.name().equals(challenge.purpose)
                || !challenge.expiresAt.isAfter(Instant.now()) || challenge.attempts >= 5) return false;
        challenge.attempts++;
        if (!encoder.matches(code, challenge.codeHash)) return false;
        if (purpose == Purpose.ACTIVATE) user.activate();
        else user.replacePasswordHash(encoder.encode(newPassword));
        challenges.delete(challenge);
        return true;
    }
}
