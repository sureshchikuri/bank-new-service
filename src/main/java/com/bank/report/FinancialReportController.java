package com.bank.report;
import java.time.LocalDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/reports")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.reports.enabled",havingValue="true")
public class FinancialReportController {
    private final FinancialReportService reports;
    public FinancialReportController(FinancialReportService reports){this.reports=reports;}
    @GetMapping("/{report}")
    public ResponseEntity<String> export(@AuthenticationPrincipal Jwt jwt,@PathVariable FinancialReportService.Report report,
        @RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="500") int limit,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to){
        long admin;
        try{admin=Long.parseLong(jwt.getSubject());if(admin<=0)throw new NumberFormatException();}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename="+report.name().toLowerCase(java.util.Locale.ROOT)+".csv")
            .cacheControl(CacheControl.noStore()).body(reports.export(admin,report,afterId,limit,from,to));
    }
}
