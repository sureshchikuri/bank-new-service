package com.bank.fraud;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public record FraudRules(BigDecimal highValue,int frequencyThreshold) {
    public FraudRules {
        if(highValue==null || highValue.signum()<=0 || highValue.scale()>2 || highValue.precision()>19 || frequencyThreshold<2)
            throw new IllegalArgumentException("Invalid fraud thresholds");
    }
    public enum Rule {HIGH_VALUE,OUTGOING_FREQUENCY}
    public List<Rule> evaluate(BigDecimal outgoing,long count){
        if(outgoing==null || outgoing.signum()<=0 || count<1)throw new IllegalArgumentException("Invalid observation");
        var result=new ArrayList<Rule>();
        if(outgoing.compareTo(highValue)>=0)result.add(Rule.HIGH_VALUE);
        if(count>=frequencyThreshold)result.add(Rule.OUTGOING_FREQUENCY);
        return List.copyOf(result);
    }
}
