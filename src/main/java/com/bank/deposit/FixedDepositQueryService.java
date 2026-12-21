package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@PreAuthorize("hasRole('CUSTOMER')")
@Transactional(readOnly=true)
public class FixedDepositQueryService {
    private final JdbcTemplate jdbc;
    public FixedDepositQueryService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Deposit(long id,long accountId,BigDecimal principal,BigDecimal annualRate,
        LocalDate openedOn,LocalDate maturesOn,String status,BigDecimal payoutAmount){}
    private static final String SELECT="SELECT f.id,f.account_id,f.principal,f.annual_rate,f.opened_on,f.matures_on,f.status,f.payout_amount FROM fixed_deposits f JOIN bank_accounts a ON a.id=f.account_id JOIN customers c ON c.id=a.customer_id WHERE c.user_id=?";
    private static final RowMapper<Deposit> MAPPER=(rs,n)->new Deposit(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getObject(5,LocalDate.class),rs.getObject(6,LocalDate.class),rs.getString(7),rs.getBigDecimal(8));
    public List<Deposit> list(long userId,long afterId,int limit){
        if(afterId<0 || limit<1 || limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return jdbc.query(SELECT+" AND f.id>? ORDER BY f.id LIMIT ?",MAPPER,userId,afterId,limit);
    }
    public Deposit get(long userId,long id){
        return jdbc.query(SELECT+" AND f.id=?",MAPPER,userId,id).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
