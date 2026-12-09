package com.example.blooddonation.dto;

import jakarta.validation.constraints.*;

public record NewMedicalUnitRequest(
        @NotBlank @Size(max = 200) String medicalUnitName,
        @NotBlank @Size(max = 50) String medicalUnitType,
        @NotBlank @Size(max = 80) String licenseNumber,
        @NotBlank @Size(max = 150) String representativeName,
        @Size(max = 20) String representativePhone,
        @NotBlank @Size(max = 20) String unitPhone,
        @NotBlank @Size(max = 255) String unitAddress,
        String description
) {}