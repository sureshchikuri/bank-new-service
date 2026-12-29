package com.bank.card;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/cards")
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.card.query.enabled",havingValue="true")
public class CardQueryController {
    private final CardQueryService queries;
    public CardQueryController(CardQueryService queries){this.queries=queries;}
    private long user(Jwt jwt){
        try{long id=Long.parseLong(jwt.getSubject());if(id<=0)throw new NumberFormatException();return id;}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    }
    @GetMapping
    public List<CardQueryService.Details> list(@AuthenticationPrincipal Jwt jwt,
        @RequestParam(name="afterId", defaultValue="0") long afterId,
        @RequestParam(name="limit", defaultValue="50") int limit) {
        return queries.list(user(jwt), afterId, limit);
    }
    @GetMapping("/{id}")
    public CardQueryService.Details details(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){
        return queries.details(user(jwt),id);
    }
    @GetMapping("/{id}/transactions")
    public List<CardQueryService.Entry> history(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return queries.history(user(jwt),id,from,to,page,size);
    }
}
