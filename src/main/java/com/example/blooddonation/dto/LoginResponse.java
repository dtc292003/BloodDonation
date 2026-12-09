package com.example.blooddonation.dto;

public record LoginResponse(

        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds,
        Integer userId,
        String fullName,
        String email,
        String role,
        boolean mustChangePassword

) {

    public LoginResponse(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresInSeconds,
            Integer userId,
            String fullName,
            String email,
            String role
    ) {
        this(
                accessToken,
                refreshToken,
                tokenType,
                expiresInSeconds,
                userId,
                fullName,
                email,
                role,
                false
        );
    }

    @Override
    public String toString() {
        return "LoginResponse[redacted]";
    }
}