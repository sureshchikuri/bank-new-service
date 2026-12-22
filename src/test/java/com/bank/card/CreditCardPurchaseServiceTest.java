package com.bank.card;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CreditCardPurchaseServiceTest {
    @Test void invalidAmountsAndPinsNeverReachDatabase(){
        var jdbc=mock(JdbcTemplate.class);
        var pins=mock(CardPinService.class);
        var service=new CreditCardPurchaseService(jdbc,pins);
        var date=LocalDate.of(2026,1,1);
        for(String amount:new String[]{"0","-1","1.001","100000000000000000"}){
            assertEquals(400,assertThrows(ResponseStatusException.class,()->service.purchase(1,2,new BigDecimal(amount),"key","1234",date)).getStatusCode().value());
        }
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.purchase(1,2,BigDecimal.ONE,"key","abc",date)).getStatusCode().value());
        verifyNoInteractions(jdbc,pins);
    }
}
