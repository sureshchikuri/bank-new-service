package com.bank.ledger;

import com.bank.account.BankAccountRepository;
import com.bank.customer.CustomerRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LedgerServiceTest {
    private final BankAccountRepository accounts=mock(BankAccountRepository.class);
    private final CustomerRepository customers=mock(CustomerRepository.class);
    private final TransactionRequestRepository requests=mock(TransactionRequestRepository.class);
    private final LedgerEntryRepository entries=mock(LedgerEntryRepository.class);
    private final EntityManager em=mock(EntityManager.class);
    private final LedgerService service=new LedgerService(accounts,customers,requests,entries,em);

    private void existingRequest() throws Exception {
        Query query=mock(Query.class);
        when(em.createNativeQuery("SELECT id FROM bank_users WHERE id = :id FOR UPDATE")).thenReturn(query);
        when(query.setParameter("id",1L)).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(1L));
        Query recovery=mock(Query.class);
        when(em.createNativeQuery("SELECT state FROM transfer_recovery WHERE user_id=:user AND idempotency_key=:key\n")).thenReturn(recovery);
        when(recovery.setParameter(anyString(),any())).thenReturn(recovery);
        when(recovery.getResultList()).thenReturn(List.of());
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest("TRANSFER:10:20:5.00".getBytes(StandardCharsets.UTF_8)));
        TransactionRequest prior=new TransactionRequest(1L,"key",hash);
        prior.id=99L;
        when(requests.findByUserIdAndKey(1L,"key")).thenReturn(Optional.of(prior));
    }

    @Test void replayReturnsOriginalReceiptWithoutPosting() throws Exception {
        existingRequest();
        assertEquals(99L,service.execute(1L,LedgerService.Operation.TRANSFER,10L,20L,new BigDecimal("5"),"key").transactionId());
        verifyNoInteractions(accounts,customers,entries);
        verify(requests,never()).saveAndFlush(any());
    }

    @Test void changedPayloadWithSameKeyConflicts() throws Exception {
        existingRequest();
        var ex=assertThrows(ResponseStatusException.class,()->service.execute(1L,LedgerService.Operation.TRANSFER,10L,20L,new BigDecimal("6"),"key"));
        assertEquals(HttpStatus.CONFLICT,ex.getStatusCode());
        verifyNoInteractions(accounts,customers,entries);
    }

    @Test void rejectsSelfTransferBeforeDatabaseAccess() {
        var ex=assertThrows(ResponseStatusException.class,()->service.execute(1L,LedgerService.Operation.TRANSFER,10L,10L,BigDecimal.ONE,"key"));
        assertEquals(HttpStatus.BAD_REQUEST,ex.getStatusCode());
        verifyNoInteractions(em,accounts,customers,requests,entries);
    }

    @Test void rejectsNegativeAmountBeforeDatabaseAccess() {
        var ex=assertThrows(ResponseStatusException.class,()->service.execute(1L,LedgerService.Operation.TRANSFER,10L,20L,BigDecimal.ONE.negate(),"key"));
        assertEquals(HttpStatus.BAD_REQUEST,ex.getStatusCode());
        verifyNoInteractions(em,accounts,customers,requests,entries);
    }
}
