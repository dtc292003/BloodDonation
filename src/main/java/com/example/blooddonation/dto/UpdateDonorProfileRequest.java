package com.example.blooddonation.dto;

import com.example.blooddonation.enums.DonationType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

public record UpdateDonorProfileRequest(
        @Size(max = 10) String bloodTypeName,
        @Positive @Digits(integer = 3, fraction = 2) BigDecimal height,
        @Positive @Digits(integer = 3, fraction = 2) BigDecimal weight,
        Boolean isAvailableForMatching,
        @PastOrPresent LocalDate selfReportedLastDonationDate,
        DonationType selfReportedDonationType,
        Boolean clearBloodType,
        Boolean clearSelfReportedHistory
) {}