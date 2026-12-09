package com.example.blooddonation.service;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class StaffTemporaryPasswordListener {
    private static final Logger log = LoggerFactory.getLogger(StaffTemporaryPasswordListener.class);
    private final EmailService emailService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void send(StaffTemporaryPasswordEvent event) {
        try {
            emailService.sendTemporaryPasswordEmail(event.toEmail(), event.temporaryPassword());
        } catch (MailException ex) {
            // Không log email, mật khẩu hoặc nội dung exception SMTP.
            log.warn("Không gửi được mật khẩu tạm STAFF; MEDICAL có thể cấp lại.");
        }
    }
}