package com.bank.auth;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AuthRateLimitFilterTest {
    @Test
    void limitsEachAddressAndResetsAfterWindow() {
        var filter = new AuthRateLimitFilter();
        for (int i = 0; i < 30; i++) assertTrue(filter.allow("192.0.2.1", 0));
        assertFalse(filter.allow("192.0.2.1", 1));
        assertTrue(filter.allow("192.0.2.2", 1));
        assertTrue(filter.allow("192.0.2.1", 60_000_000_000L));
    }
}
