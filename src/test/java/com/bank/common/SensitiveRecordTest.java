package com.bank.common;

import com.bank.auth.ChallengeController;
import com.bank.auth.LoginController;
import com.bank.auth.RegistrationController;
import com.bank.customer.CustomerController;
import com.bank.customer.CustomerService;
import com.bank.admin.AdminQueueController;
import com.bank.account.AccountService;
import com.bank.notification.NotificationQueue;
import com.bank.report.OperationalAlertQueue;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SensitiveRecordTest {
    @Test
    void logRepresentationsOmitCredentialsIdentifiersAndPersonalData() {
        String marker = "synthetic-private-value";
        var login = new LoginController.Request(marker, marker);
        var token = new LoginController.Result(marker, marker, 900);
        var profile = new CustomerController.CreateRequest(marker, null, marker, marker, marker, marker);
        var records = List.<Record>of(
            login, token, profile,
            new ChallengeController.EmailRequest(marker),
            new ChallengeController.VerifyRequest(marker, marker),
            new ChallengeController.ResetRequest(marker, marker, marker),
            new RegistrationController.Request(marker, marker),
            new CustomerService.Profile(1L, marker, null, marker, marker, null),
            new AdminQueueController.Customer(1L, marker, marker),
            new AdminQueueController.Cheque(1L, marker, marker),
            new AccountService.View(1L, marker, null, null, null),
            new NotificationQueue.Claim(1L, marker, marker, 1),
            new OperationalAlertQueue.Claim(1L, marker, 1));
        for (var record : records) {
            assertEquals(record.getClass().getSimpleName() + "[REDACTED]", record.toString());
        }
        assertEquals(marker, login.password());
        assertEquals(marker, token.accessToken());
        assertEquals(marker, profile.aadhaar());
    }
}
