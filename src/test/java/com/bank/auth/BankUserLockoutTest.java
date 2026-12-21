package com.bank.auth;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BankUserLockoutTest {
    @Test
    void locksAfterFiveFailuresAndExpires() {
        var user = new BankUser("test@example.invalid", "test-hash");
        var now = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 0; i < 4; i++) user.recordFailure(now);
        assertFalse(user.isLocked(now));
        user.recordFailure(now);
        assertTrue(user.isLocked(now.plusSeconds(899)));
        assertFalse(user.isLocked(now.plusSeconds(900)));
        user.recordFailure(now.plusSeconds(900));
        assertFalse(user.isLocked(now.plusSeconds(900)));
    }

    @Test
    void passwordResetClearsLockout() {
        var user = new BankUser("test@example.invalid", "old-hash");
        var now = Instant.now();
        for (int i = 0; i < 5; i++) user.recordFailure(now);
        user.replacePasswordHash("new-hash");
        assertFalse(user.isLocked(now));
        assertEquals("new-hash", user.getPasswordHash());
    }
}
