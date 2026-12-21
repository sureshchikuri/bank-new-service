package com.bank.common;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class ApiExceptionHandlerTest {
    private final ApiExceptionHandler handler=new ApiExceptionHandler();

    @Test void preservesStatusWithoutLeakingReason() {
        var response=handler.status(new ResponseStatusException(HttpStatus.NOT_FOUND,"private account data"));
        assertEquals(HttpStatus.NOT_FOUND,response.getStatusCode());
        assertEquals(404,response.getBody().getStatus());
        assertFalse(response.getBody().getDetail().contains("private account data"));
    }

    @Test void integrityConflictDoesNotExposeDatabaseDetails() {
        var response=handler.conflict(new DataIntegrityViolationException("secret SQL"));
        assertEquals(HttpStatus.CONFLICT,response.getStatusCode());
        assertFalse(response.getBody().getDetail().contains("secret SQL"));
    }

    @Test void optimisticLockFailureReturnsConflict() {
        var response=handler.concurrent(new OptimisticLockingFailureException("internal version"));
        assertEquals(HttpStatus.CONFLICT,response.getStatusCode());
        assertEquals(409,response.getBody().getStatus());
    }

    @Test void invalidRequestReturnsBadRequest() {
        var response=handler.invalid(new IllegalArgumentException("private input"));
        assertEquals(HttpStatus.BAD_REQUEST,response.getStatusCode());
        assertEquals("Invalid request.",response.getBody().getDetail());
    }
}
