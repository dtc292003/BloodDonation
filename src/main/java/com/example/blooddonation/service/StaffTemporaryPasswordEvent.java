package com.example.blooddonation.service;

public record StaffTemporaryPasswordEvent(String toEmail, String temporaryPassword) {
    @Override public String toString() {
        return "StaffTemporaryPasswordEvent[REDACTED]";
    }
}