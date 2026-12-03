package com.example.blooddonation.service;

import com.example.blooddonation.dto.ForgotPasswordRequest;
import com.example.blooddonation.dto.ResetPasswordRequest;

public interface PasswordResetService {
    void forgotPassword(ForgotPasswordRequest request);
    void resetPassword(ResetPasswordRequest request);
}