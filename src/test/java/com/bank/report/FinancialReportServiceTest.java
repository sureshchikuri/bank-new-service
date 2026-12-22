package com.bank.report;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class FinancialReportServiceTest {
    @Test void escapesCsv(){
        assertEquals("\"-12.50\"",FinancialReportService.csv("-12.50"));
        assertEquals("\"'=1+1\"",FinancialReportService.csv("=1+1"));
        assertEquals("\"a,b\"\"c\"",FinancialReportService.csv("a,b\"c"));
        assertEquals("",FinancialReportService.csv(null));
    }
}
