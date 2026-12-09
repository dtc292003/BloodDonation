package com.example.blooddonation.dto;
import com.example.blooddonation.enums.EmploymentStatus;
import jakarta.validation.constraints.NotNull;

public record EmployeeStatusRequest(
        @NotNull EmploymentStatus employmentStatus
) {}