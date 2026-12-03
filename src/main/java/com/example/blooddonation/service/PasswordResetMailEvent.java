package com.example.blooddonation.service;

public record PasswordResetMailEvent(
        String toEmail,
        String otp
) {
    @Override
    public String toString(){
        return "PasswordResetMailEvent[redacted]";
    }
}