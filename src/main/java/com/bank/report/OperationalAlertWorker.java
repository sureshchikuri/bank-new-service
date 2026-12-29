package com.bank.report;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name={"bank.reconciliation.enabled","bank.reconciliation.alerts.email.enabled"},havingValue="true")
public class OperationalAlertWorker {
    private final OperationalAlertQueue queue;
    private final JavaMailSender mail;
    private final String from,to;
    public OperationalAlertWorker(OperationalAlertQueue queue,JavaMailSender mail,
        @Value("${bank.reconciliation.alerts.email.from}") String from,
        @Value("${bank.reconciliation.alerts.email.to}") String to){
        this.queue=queue;this.mail=mail;this.from=address(from);this.to=address(to);
    }
    private static String address(String value){
        try {
            if(value==null || value.isBlank() || value.indexOf('\r')>=0 || value.indexOf('\n')>=0)throw new IllegalArgumentException();
            var parsed=new InternetAddress(value,true);parsed.validate();
            if(parsed.isGroup() || !value.equals(parsed.getAddress()) || !value.contains("@"))throw new IllegalArgumentException();
            return value;
        } catch(jakarta.mail.internet.AddressException | IllegalArgumentException e){
            throw new IllegalArgumentException("Operational alert sender and recipient must be explicitly configured single mail addresses");
        }
    }
    @Scheduled(fixedDelay=60000)
    public void deliver(){
        for(int i=0;i<10;i++){
            var claim=queue.claim();
            if(claim.isEmpty())return;
            var c=claim.get();
            try {
                var message=new SimpleMailMessage();
                message.setFrom(from);message.setTo(to);
                message.setSubject("Bank operational reconciliation alert");
                message.setText("A completed reconciliation run contains observations requiring review. Sign in to the authorized administrator dashboard. No account or customer details are included.");
                mail.send(message);
            } catch(RuntimeException e){queue.failed(c);continue;}
            queue.sent(c);
        }
    }
}
