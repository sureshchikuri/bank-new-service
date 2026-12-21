package com.bank.cheque;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChequePresentationService {
    private final JdbcTemplate jdbc;
    public ChequePresentationService(JdbcTemplate jdbc){this.jdbc=jdbc;}

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public void present(long id){
        var statuses=jdbc.query("SELECT q.status FROM cheques q JOIN cheque_books b ON b.id=q.book_id WHERE q.id=? AND b.status='ISSUED' FOR UPDATE",
            (rs,n)->rs.getString(1),id);
        if(statuses.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if("PRESENTED".equals(statuses.getFirst()))return;
        if(!"UNUSED".equals(statuses.getFirst()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("UPDATE cheques SET status='PRESENTED',version=version+1 WHERE id=?",id);
    }
}
