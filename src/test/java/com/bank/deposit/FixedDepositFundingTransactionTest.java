package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FixedDepositFundingTransactionTest {
    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean DataSource dataSource() { return mock(DataSource.class); }
        @Bean DataSourceTransactionManager transactionManager(DataSource ds) {
            return new DataSourceTransactionManager(ds);
        }
        @Bean JdbcTemplate jdbcTemplate() { return mock(JdbcTemplate.class); }
        @Bean ApprovedFixedDepositRateService rates() {
            return mock(ApprovedFixedDepositRateService.class);
        }
        @Bean FixedDepositFundingValidation funding(JdbcTemplate jdbc, ApprovedFixedDepositRateService rates) {
            return new FixedDepositFundingValidation(jdbc,rates);
        }
    }

    @Test void rejectsInvocationOutsideTransactionBeforeAccessingDatabase() {
        try (var context=new AnnotationConfigApplicationContext(Config.class)) {
            var service=context.getBean(FixedDepositFundingValidation.class);
            // Spring invokes JdbcTemplate lifecycle methods during context startup.
            // Verify only interactions caused by the funding invocation.
            clearInvocations(context.getBean(JdbcTemplate.class),
                context.getBean(ApprovedFixedDepositRateService.class));
            var opening=LocalDate.of(2090,1,1);
            assertThrows(IllegalTransactionStateException.class,
                ()->service.lockAndValidate(1,2,new BigDecimal("1000.00"),opening,opening.plusDays(30)));
            verifyNoInteractions(context.getBean(JdbcTemplate.class),
                context.getBean(ApprovedFixedDepositRateService.class));
        }
    }
}
