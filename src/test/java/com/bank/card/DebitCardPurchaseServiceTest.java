package com.bank.card;
import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DebitCardPurchaseServiceTest {
    @Test void rejectsInvalidRequestsBeforePosting(){
        var jdbc=mock(JdbcTemplate.class);
        var pins=mock(CardPinService.class);
        var ledger=mock(LedgerService.class);
        var service=new DebitCardPurchaseService(jdbc,pins,ledger);
        for(String amount:new String[]{"0","-1","1.001","100000000000000000"}){
            assertEquals(400,assertThrows(ResponseStatusException.class,()->service.purchase(1,2,new BigDecimal(amount),"key","1234",LocalDate.of(2026,1,1))).getStatusCode().value());
        }
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.purchase(1,2,BigDecimal.ONE,"key","abc",LocalDate.of(2026,1,1))).getStatusCode().value());
        verifyNoInteractions(jdbc,pins,ledger);
    }
}
