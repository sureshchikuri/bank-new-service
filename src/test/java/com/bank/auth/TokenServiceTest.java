package com.bank.auth;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;
import static org.junit.jupiter.api.Assertions.*;

class TokenServiceTest {
    @Test
    void issuesVerifiableShortLivedToken() {
        var config = new JwtConfiguration(Base64.getEncoder().encodeToString(new byte[32]));
        var token = new TokenService(config.jwtEncoder())
            .issue(new LoginService.Identity(42L, "CUSTOMER"));
        var jwt = config.jwtDecoder().decode(token);
        assertEquals("42", jwt.getSubject());
        assertEquals(java.util.List.of("CUSTOMER"), jwt.getClaimAsStringList("roles"));
        assertEquals(900, java.time.Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt()).toSeconds());
        byte[] other = new byte[32];
        other[0] = 1;
        var wrong = new JwtConfiguration(Base64.getEncoder().encodeToString(other));
        assertThrows(JwtException.class, () -> wrong.jwtDecoder().decode(token));
    }
}
