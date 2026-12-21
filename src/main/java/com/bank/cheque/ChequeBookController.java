package com.bank.cheque;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cheque-books")
public class ChequeBookController {
    private final ChequeBookService books;
    public ChequeBookController(ChequeBookService books){this.books=books;}
    public record BookRequest(@NotNull @Positive Long accountId,
        @NotNull @Min(1) @Max(100) Integer leaves){}
    public record BookReceipt(long bookId){}
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CUSTOMER')")
    public BookReceipt request(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody BookRequest request){
        return new BookReceipt(books.request(Long.parseLong(jwt.getSubject()),request.accountId(),request.leaves()));
    }
    @PostMapping("/{bookId}/issue")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void issue(@PathVariable long bookId){
        books.issue(bookId);
    }

    @PostMapping("/{bookId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void reject(@PathVariable long bookId){books.reject(bookId);}
    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    public java.util.List<ChequeBookService.BookStatus> list(@AuthenticationPrincipal Jwt jwt){
        return books.list(Long.parseLong(jwt.getSubject()));
    }
}
