package com.bank.deposit;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class FixedDepositRateApprovalService {
    private final JdbcTemplate jdbc;
    public FixedDepositRateApprovalService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private record Card(LocalDate start, LocalDate end, String status) {}

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public void approve(long cardId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        long actor;
        try { actor = Long.parseLong(jwt.getSubject()); }
        catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
        jdbc.queryForObject("SELECT id FROM fixed_deposit_approval_lock WHERE id=1 FOR UPDATE", Integer.class);
        var admins = jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN' FOR UPDATE",
                (rs,n)->rs.getLong(1), actor);
        if (admins.size()!=1) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var cards = jdbc.query("SELECT effective_from,effective_until_exclusive,approval_status FROM fixed_deposit_rate_cards WHERE id=? FOR UPDATE",
                (rs,n)->new Card(rs.getDate(1).toLocalDate(),rs.getDate(2).toLocalDate(),rs.getString(3)),cardId);
        if(cards.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var card=cards.get(0);
        if(!"DRAFT".equals(card.status())) throw conflict();
        var overlaps=jdbc.query("""
            SELECT id FROM fixed_deposit_rate_cards
            WHERE approval_status='APPROVED' AND effective_from < ? AND effective_until_exclusive > ?
            FOR UPDATE
            """,(rs,n)->rs.getLong(1),card.end(),card.start());
        if(!overlaps.isEmpty()) throw conflict();
        var bands=jdbc.query("SELECT minimum_days,maximum_days,annual_rate FROM fixed_deposit_rate_bands WHERE rate_card_id=? FOR UPDATE",
                (rs,n)->new FixedDepositRateCard.Band(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3)),cardId);
        try { new FixedDepositRateCard("approval-validation",card.start(),card.end(),bands); }
        catch(IllegalArgumentException e) { throw conflict(); }
        if(jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=? AND approval_status='DRAFT'",actor,cardId)!=1)
            throw conflict();
    }
    private ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT,"Rate card cannot be approved");
    }
}
