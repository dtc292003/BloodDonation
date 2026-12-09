package com.example.blooddonation.dto;

import com.example.blooddonation.enums.DonationType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateDonorProfileRequest(
        @Size(max = 10) String bloodTypeName,
        @NotNull @Positive @Digits(integer = 3, fraction = 2) BigDecimal height,
        @NotNull @Positive @Digits(integer = 3, fraction = 2) BigDecimal weight,
        Boolean isAvailableForMatching,
        @PastOrPresent LocalDate selfReportedLastDonationDate,
        DonationType selfReportedDonationType
) {}