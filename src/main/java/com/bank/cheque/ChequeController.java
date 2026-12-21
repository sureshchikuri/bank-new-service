package com.bank.cheque;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/cheques")
@PreAuthorize("hasRole('CUSTOMER')")
public class ChequeController {
    private final JdbcTemplate jdbc;
    public ChequeController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record ChequeStatus(long id,long bookId,String number,String status){}
    @GetMapping
    public List<ChequeStatus> list(@AuthenticationPrincipal Jwt jwt){
        return jdbc.query("SELECT q.id,q.book_id,q.cheque_number,q.status FROM cheques q JOIN cheque_books b ON b.id=q.book_id JOIN bank_accounts a ON a.id=b.account_id JOIN customers c ON c.id=a.customer_id WHERE c.user_id=? ORDER BY q.id DESC",
            (rs,n)->new ChequeStatus(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4)),Long.parseLong(jwt.getSubject()));
    }
    @PostMapping("/{id}/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void stop(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){
        long user=Long.parseLong(jwt.getSubject());
        var statuses=jdbc.query("SELECT q.status FROM cheques q JOIN cheque_books b ON b.id=q.book_id JOIN bank_accounts a ON a.id=b.account_id JOIN customers c ON c.id=a.customer_id WHERE q.id=? AND c.user_id=? FOR UPDATE",
            (rs,n)->rs.getString(1),id,user);
        if(statuses.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String status=statuses.getFirst();
        if("STOPPED".equals(status))return;
        if(!"UNUSED".equals(status))throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("UPDATE cheques SET status='STOPPED',version=version+1 WHERE id=?",id);
    }
}
