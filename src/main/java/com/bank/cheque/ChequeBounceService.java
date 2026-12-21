package com.bank.cheque;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChequeBounceService {
    private final JdbcTemplate jdbc;
    public ChequeBounceService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void bounce(long id){
        var statuses=jdbc.query("SELECT q.status FROM cheques q JOIN cheque_books b ON b.id=q.book_id WHERE q.id=? AND b.status='ISSUED' FOR UPDATE",
            (rs,n)->rs.getString(1),id);
        if(statuses.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if("BOUNCED".equals(statuses.getFirst()))return;
        if(!"PRESENTED".equals(statuses.getFirst()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(jdbc.update("UPDATE cheques SET status='BOUNCED',version=version+1 WHERE id=? AND status='PRESENTED'",id)!=1)
            throw new IllegalStateException("Cheque return state changed");
    }
}
