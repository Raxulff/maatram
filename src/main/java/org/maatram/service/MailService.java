package org.maatram.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Service;
import java.util.Properties;

/** Sends plain-text email over SMTP. Inactive (isConfigured() == false) until MAIL_HOST is set. */
@Service
public class MailService {
    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private final JavaMailSenderImpl sender;
    private final String from;
    private final boolean configured;

    public MailService(@Value("${maatram.mail.host:}") String host,
                       @Value("${maatram.mail.port:587}") int port,
                       @Value("${maatram.mail.username:}") String username,
                       @Value("${maatram.mail.password:}") String password,
                       @Value("${maatram.mail.from:}") String from) {
        this.configured = host != null && !host.isBlank();
        this.from = (from == null || from.isBlank()) ? username : from;
        this.sender = new JavaMailSenderImpl();
        if (configured) {
            sender.setHost(host); sender.setPort(port);
            if (username != null && !username.isBlank()) { sender.setUsername(username); sender.setPassword(password); }
            Properties p = sender.getJavaMailProperties();
            p.put("mail.smtp.auth", String.valueOf(username != null && !username.isBlank()));
            p.put("mail.smtp.starttls.enable", String.valueOf(port != 465));
            p.put("mail.smtp.ssl.enable", String.valueOf(port == 465));
            p.put("mail.smtp.connectiontimeout", "8000");
            p.put("mail.smtp.timeout", "8000");
            p.put("mail.smtp.writetimeout", "8000");
            log.info("SMTP mail enabled via {}:{}", host, port);
        } else {
            log.warn("SMTP not configured (MAIL_HOST empty): verification codes are only echoed in dev mode");
        }
    }

    public boolean isConfigured() { return configured; }

    public void send(String to, String subject, String body) {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(from); m.setTo(to); m.setSubject(subject); m.setText(body);
        sender.send(m);
    }
}
