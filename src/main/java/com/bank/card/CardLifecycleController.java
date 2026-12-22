package com.bank.card;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name="bank.card.lifecycle.enabled",havingValue="true")
public class CardLifecycleController {
    private final CardPinService pins;
    public CardLifecycleController(CardPinService pins){this.pins=pins;}
    public record Pin(@NotNull @Pattern(regexp="[0-9]{4}") String pin){
        @Override public String toString(){return "Pin[REDACTED]";}
    }
    public record Reset(@Positive long ownerId){}
    private long identity(Jwt jwt){
        try {
            long id=Long.parseLong(jwt.getSubject());
            if(id<=0)throw new NumberFormatException();
            return id;
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    }
    @PostMapping("/api/cards/{id}/activate")
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void activate(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Pin request){
        pins.activate(identity(jwt),id,request.pin());
    }
    @PostMapping("/api/cards/{id}/block")
    @PreAuthorize("hasRole('CUSTOMER')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){
        pins.block(identity(jwt),id);
    }
    @PostMapping("/api/admin/cards/{id}/authorize-reset")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@Valid @RequestBody Reset request){
        pins.authorizeReset(identity(jwt),request.ownerId(),id);
    }
}
