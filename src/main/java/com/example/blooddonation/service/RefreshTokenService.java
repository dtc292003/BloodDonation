package com.example.blooddonation.service;

import com.example.blooddonation.entity.User;

public interface RefreshTokenService {
    record RotationResult(User user, String refreshToken) {
        @Override
        public String toString() {
            return "RotationResult[redacted]";
        }
    }

    String issue(User user);
    RotationResult rotate(String rawToken);
    void revoke(String rawToken);
}