package com.bank.card;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CardIssuanceServiceTest {
    @Test void rejectsInvalidTermsBeforeDatabaseAccess(){
        var jdbc=mock(JdbcTemplate.class);
        var cards=mock(CardRepository.class);
        var service=new CardIssuanceService(jdbc,cards);
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.issue(1,2,3,Card.Type.CREDIT,BigDecimal.TEN,BigDecimal.ZERO,"key")).getStatusCode().value());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.issue(1,2,3,Card.Type.DEBIT,BigDecimal.TEN,BigDecimal.ZERO,"bad key")).getStatusCode().value());
        verifyNoInteractions(jdbc,cards);
    }
}
