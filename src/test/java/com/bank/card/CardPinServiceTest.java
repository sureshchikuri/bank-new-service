package com.bank.card;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CardPinServiceTest {
    @Test void rejectsMalformedPinsBeforeDatabaseAccess(){
        var jdbc=mock(JdbcTemplate.class);
        var service=new CardPinService(jdbc);
        for(String pin:new String[]{null,"123","12345","abcd","12 4"}){
            assertEquals(400,assertThrows(ResponseStatusException.class,()->service.activate(1,2,pin)).getStatusCode().value());
            assertEquals(400,assertThrows(ResponseStatusException.class,()->service.verify(1,2,pin)).getStatusCode().value());
        }
        verifyNoInteractions(jdbc);
    }
}
