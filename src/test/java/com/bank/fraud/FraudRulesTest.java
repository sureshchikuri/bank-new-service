package com.bank.fraud;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FraudRulesTest {
    private final FraudRules rules=new FraudRules(new BigDecimal("100000.00"),5);
    @Test void boundaries(){
        assertEquals(List.of(),rules.evaluate(new BigDecimal("99999.99"),4));
        assertEquals(List.of(FraudRules.Rule.HIGH_VALUE),rules.evaluate(new BigDecimal("100000"),4));
        assertEquals(List.of(FraudRules.Rule.OUTGOING_FREQUENCY),rules.evaluate(BigDecimal.ONE,5));
        assertEquals(List.of(FraudRules.Rule.HIGH_VALUE,FraudRules.Rule.OUTGOING_FREQUENCY),rules.evaluate(new BigDecimal("100000"),5));
    }
    @Test void invalidThresholds(){
        assertThrows(IllegalArgumentException.class,()->new FraudRules(BigDecimal.ZERO,5));
        assertThrows(IllegalArgumentException.class,()->new FraudRules(BigDecimal.ONE,1));
        assertThrows(IllegalArgumentException.class,()->rules.evaluate(BigDecimal.ZERO,1));
    }
}
