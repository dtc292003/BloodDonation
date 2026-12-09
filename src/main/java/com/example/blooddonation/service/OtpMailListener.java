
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
public class OtpMailListener {

    private static final Logger log =
            LoggerFactory.getLogger(OtpMailListener.class);

    private final EmailService emailService;

    // 1. Gửi OTP xác minh email khi đăng ký
    @TransactionalEventListener(
            phase = TransactionPhase.AFTER_COMMIT
    )
    public void sendOtp(OtpMailEvent event) {

        try {
            emailService.sendOtpEmail(
                    event.toEmail(),
                    event.otp()
            );

            log.info("Đã gửi OTP xác minh email");

        } catch (MailException ex) {
            log.error("Không thể gửi OTP xác minh email", ex);
        }
    }

    // 2. Gửi OTP đặt lại mật khẩu
    @TransactionalEventListener(
            phase = TransactionPhase.AFTER_COMMIT
    )
    public void sendPasswordResetOtp(
            PasswordResetMailEvent event
    ) {

        log.info("Đã nhận sự kiện gửi OTP đặt lại mật khẩu");

        try {
            emailService.sendPasswordResetEmail(
                    event.toEmail(),
                    event.otp()
            );

            log.info("Đã gửi OTP đặt lại mật khẩu thành công");

        } catch (MailException ex) {
            log.error(
                    "Không thể gửi OTP đặt lại mật khẩu",
                    ex
            );
        }
    }
}
