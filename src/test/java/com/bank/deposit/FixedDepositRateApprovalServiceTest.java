package com.bank.deposit;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FixedDepositRateApprovalServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FixedDepositRateApprovalService service = new FixedDepositRateApprovalService(jdbc);

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    private void authenticate(String subject) {
        Jwt jwt = Jwt.withTokenValue("test").header("alg","none")
            .subject(subject).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(
            new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @Test void rejectsMissingIdentityBeforeDatabaseAccess() {
        SecurityContextHolder.clearContext();
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.approve(1)).getStatusCode().value());
        verifyNoInteractions(jdbc);
    }

    @Test void rejectsMalformedSubjectBeforeDatabaseAccess() {
        authenticate("invalid");
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.approve(1)).getStatusCode().value());
        verifyNoInteractions(jdbc);
    }

    @Test void rejectsAdminClaimWithoutDatabaseAdminRole() {
        authenticate("42");
        when(jdbc.queryForObject("SELECT id FROM fixed_deposit_approval_lock WHERE id=1 FOR UPDATE",Integer.class)).thenReturn(1);
        when(jdbc.query(eq("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE"),
            org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(42L))).thenReturn(List.of());
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.approve(1)).getStatusCode().value());
        verifyNoMoreInteractionsAfterRoleCheck();
    }

    private void verifyNoMoreInteractionsAfterRoleCheck() {
        verify(jdbc).queryForObject("SELECT id FROM fixed_deposit_approval_lock WHERE id=1 FOR UPDATE",Integer.class);
        verify(jdbc).query(eq("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE"),
            org.mockito.ArgumentMatchers.<RowMapper<Long>>any(),eq(42L));
        verifyNoMoreInteractions(jdbc);
    }
}
