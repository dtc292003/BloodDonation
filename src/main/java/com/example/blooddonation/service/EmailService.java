package com.example.blooddonation.service;

public interface EmailService {


    void sendOtpEmail(
            String toEmail,
            String otp
    );

    void sendPasswordResetEmail(
            String toEmail,
            String otp
    );

    void sendTemporaryPasswordEmail(
            String toEmail,
            String temporaryPassword
    );
}