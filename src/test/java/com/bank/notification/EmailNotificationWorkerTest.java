package com.bank.notification;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import static org.mockito.Mockito.*;

class EmailNotificationWorkerTest {
    @Test void sendsAndAcknowledges(){
        var q=mock(NotificationQueue.class);var mail=mock(JavaMailSender.class);
        var c=new NotificationQueue.Claim(1,"token","test@example.test",1);
        when(q.claim()).thenReturn(Optional.of(c),Optional.empty());
        new EmailNotificationWorker(q,mail,"bank@example.test").deliver();
        verify(mail).send(any(SimpleMailMessage.class));verify(q).sent(c);verify(q,never()).failed(c);
    }
    @Test void retriesTransportFailure(){
        var q=mock(NotificationQueue.class);var mail=mock(JavaMailSender.class);
        var c=new NotificationQueue.Claim(1,"token","test@example.test",1);
        when(q.claim()).thenReturn(Optional.of(c),Optional.empty());
        doThrow(new MailSendException("test")).when(mail).send(any(SimpleMailMessage.class));
        new EmailNotificationWorker(q,mail,"bank@example.test").deliver();
        verify(q).failed(c);verify(q,never()).sent(c);
    }
}
