package com.example.blooddonation.service;

import com.example.blooddonation.dto.ResendOtpRequest;
import com.example.blooddonation.dto.VerifyEmailRequest;

public interface EmailOtpService {

    void createAndSendOtp(Integer userId);

    void verifyEmail(VerifyEmailRequest request);

    void resendOtp(ResendOtpRequest request);
}