package com.bank.notification;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name="bank.notification.email.enabled",havingValue="true")
public class EmailNotificationWorker {
    private final NotificationQueue queue;
    private final JavaMailSender mail;
    private final String from;
    public EmailNotificationWorker(NotificationQueue queue,JavaMailSender mail,@Value("${bank.notification.email.from}") String from){
        this.queue=queue;this.mail=mail;this.from=from;
    }
    @Scheduled(fixedDelayString="${bank.notification.email.poll-ms:30000}")
    public void deliver(){
        for(int i=0;i<20;i++){
            var next=queue.claim();
            if(next.isEmpty())return;
            var c=next.get();
            try{
                if(c.email()==null || c.email().isBlank())throw new IllegalStateException("Missing recipient");
                var message=new SimpleMailMessage();
                message.setFrom(from);message.setTo(c.email());
                message.setSubject("Bank account activity");
                message.setText("An account activity event has been recorded. Sign in to your banking application to review it. Never share your PIN or password.");
                mail.send(message);
            }catch(RuntimeException e){queue.failed(c);continue;}
            queue.sent(c);
        }
    }
}
