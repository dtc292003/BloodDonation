package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.EmailService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class EmailServiceImpl implements EmailService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String senderEmail;

    // SEND EMAIL VERIFICATION OTP
    @Override
    public void sendOtpEmail(String toEmail, String otp) {

        SimpleMailMessage message = new SimpleMailMessage();

        message.setFrom(senderEmail);
        message.setTo(toEmail);
        message.setSubject(
                "BloodDonation - Mã xác minh email"
        );

        message.setText(
                "Xin chào!\n\n" +
                        "Mã OTP xác minh tài khoản BloodDonation của bạn là:\n\n" +
                        otp + "\n\n" +
                        "Mã có hiệu lực trong 5 phút.\n" +
                        "Không chia sẻ mã này với bất kỳ ai.\n\n" +
                        "Trân trọng,\n" +
                        "BloodDonation Team"
        );

        mailSender.send(message);
    }

    // SEND PASSWORD RESET OTP
    @Override
    public void sendPasswordResetEmail(
            String toEmail,
            String otp
    ) {

        SimpleMailMessage message = new SimpleMailMessage();

        message.setFrom(senderEmail);
        message.setTo(toEmail);
        message.setSubject(
                "BloodDonation - Đặt lại mật khẩu"
        );

        message.setText(
                "Xin chào!\n\n" +
                        "Chúng tôi đã nhận được yêu cầu đặt lại mật khẩu " +
                        "tài khoản BloodDonation của bạn.\n\n" +
                        "Mã OTP đặt lại mật khẩu là:\n\n" +
                        otp + "\n\n" +
                        "Mã có hiệu lực trong 5 phút.\n" +
                        "Nếu bạn không thực hiện yêu cầu này, " +
                        "vui lòng bỏ qua email.\n" +
                        "Không chia sẻ mã OTP với bất kỳ ai.\n\n" +
                        "Trân trọng,\n" +
                        "BloodDonation Team"
        );

        mailSender.send(message);
    }

    // SEND TEMPORARY PASSWORD
    @Override
    public void sendTemporaryPasswordEmail(
            String toEmail,
            String temporaryPassword
    ) {

        SimpleMailMessage message = new SimpleMailMessage();

        message.setFrom(senderEmail);
        message.setTo(toEmail);
        message.setSubject(
                "BloodDonation - Tài khoản nhân viên"
        );

        message.setText(
                "Xin chào!\n\n" +
                        "Bạn đã được cấp tài khoản nhân viên BloodDonation.\n\n" +
                        "Email đăng nhập: " + toEmail + "\n" +
                        "Mật khẩu tạm: " + temporaryPassword + "\n\n" +
                        "Vui lòng đăng nhập và đổi mật khẩu ngay trong lần đầu.\n" +
                        "Không chia sẻ thông tin đăng nhập với bất kỳ ai.\n\n" +
                        "Trân trọng,\n" +
                        "BloodDonation Team"
        );

        mailSender.send(message);
    }
}