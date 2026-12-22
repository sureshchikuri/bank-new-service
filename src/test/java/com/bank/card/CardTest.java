package com.bank.card;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CardTest {
    private static BigDecimal amount(String s){return new BigDecimal(s);}
    @Test void createsInactiveTokenizedDebitCard(){
        var card=new Card(1,Card.Type.DEBIT,amount("5000"),BigDecimal.ZERO);
        assertEquals(Card.Status.INACTIVE,card.getStatus());
        assertEquals(Card.Type.DEBIT,card.getType());
        assertEquals(amount("0.00"),card.getOutstanding());
        assertEquals(amount("0.00"),card.getCreditLimit());
        assertDoesNotThrow(()->UUID.fromString(card.getToken()));
        assertTrue(card.getLastFour().matches("[0-9]{4}"));
        assertNotEquals(card.getToken(),new Card(1,Card.Type.DEBIT,amount("5000"),BigDecimal.ZERO).getToken());
    }
    @Test void validatesCreditLimits(){
        var card=new Card(1,Card.Type.CREDIT,amount("5000"),amount("25000"));
        assertEquals(amount("25000.00"),card.getCreditLimit());
        assertThrows(IllegalArgumentException.class,()->new Card(1,Card.Type.CREDIT,amount("5000"),BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->new Card(1,Card.Type.DEBIT,amount("5000"),amount("1")));
    }
    @Test void rejectsInvalidAmountsAndIdentity(){
        assertThrows(IllegalArgumentException.class,()->new Card(0,Card.Type.DEBIT,amount("5000"),BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->new Card(1,null,amount("5000"),BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->new Card(1,Card.Type.DEBIT,amount("0"),BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->new Card(1,Card.Type.DEBIT,amount("1.001"),BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->new Card(1,Card.Type.CREDIT,amount("1"),amount("100000000000000000")));
    }
}
