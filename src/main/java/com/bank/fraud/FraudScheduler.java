package com.bank.fraud;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name="bank.fraud.enabled",havingValue="true")
public class FraudScheduler {
    private final FraudScanJob job;
    private final FraudRules rules;
    public FraudScheduler(FraudScanJob job,@Value("${bank.fraud.high-value}") BigDecimal highValue,
        @Value("${bank.fraud.frequency-threshold}") int frequency){
        this.job=job;this.rules=new FraudRules(highValue,frequency);
    }
    @Scheduled(fixedDelayString="${bank.fraud.poll-ms:60000}")
    public void scan(){job.runBatch(rules);}
}
