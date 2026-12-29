package com.bank.report;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name={"bank.reconciliation.enabled","bank.reconciliation.scheduling.enabled"},havingValue="true")
public class ReconciliationScheduler {
    private final ReconciliationService service;
    public ReconciliationScheduler(ReconciliationService service){this.service=service;}
    @Scheduled(fixedDelay=60000)
    public void scan(){service.advanceScheduled();}
}
