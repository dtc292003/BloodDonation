package com.example.blooddonation.dto;
import java.time.LocalDateTime;

public record StaffInvitationResponse(
        EmployeeResponse employee,
        LocalDateTime temporaryPasswordExpiresAt,
        String message
) {}