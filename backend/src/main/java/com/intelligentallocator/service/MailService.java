package com.intelligentallocator.service;

import com.intelligentallocator.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/** Sends e-mail through SMTP when SMTP_HOST is set; otherwise the message is written to the log (so reset links are usable in development). */
@Service
public class MailService {
    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private final ObjectProvider<JavaMailSender> sender;
    private final AppProperties props;
    private final String smtpHost;

    public MailService(ObjectProvider<JavaMailSender> sender, AppProperties props, @Value("${spring.mail.host:}") String smtpHost) {
        this.sender = sender;
        this.props = props;
        this.smtpHost = smtpHost;
    }

    @Async
    public void send(String to, String subject, String body) {
        JavaMailSender mail = sender.getIfAvailable();
        if (mail == null || smtpHost == null || smtpHost.isBlank()) {
            log.warn("E-mail not configured (SMTP_HOST empty). Message to {}:\nSubject: {}\n{}", to, subject, body);
            return;
        }
        try {
            SimpleMailMessage m = new SimpleMailMessage();
            m.setFrom(props.mail().from());
            m.setTo(to);
            m.setSubject(subject);
            m.setText(body);
            mail.send(m);
        } catch (Exception e) {
            log.error("could not send e-mail to {}", to, e);
        }
    }
}
