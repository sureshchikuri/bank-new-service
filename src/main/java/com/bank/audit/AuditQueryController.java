package com.bank.audit;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/audit-events")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.audit.query.enabled",havingValue="true")
public class AuditQueryController {
    private final AuditQueryService queries;
    public AuditQueryController(AuditQueryService queries){this.queries=queries;}
    @GetMapping
    public List<AuditQueryService.Event> history(@AuthenticationPrincipal Jwt jwt,
        @RequestParam(required=false) Long actor,@RequestParam(required=false) String action,
        @RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="50") int limit){
        long admin;
        try{admin=Long.parseLong(jwt.getSubject());if(admin<=0)throw new NumberFormatException();}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        return queries.history(admin,actor,action,afterId,limit);
    }
}
