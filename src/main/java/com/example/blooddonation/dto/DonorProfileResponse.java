package com.example.blooddonation.dto;

import com.example.blooddonation.enums.BloodTypeSource;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.DonorStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record DonorProfileResponse(
        Integer donorId,
        Integer userId,
        String bloodTypeName,
        BloodTypeSource bloodTypeSource,
        LocalDateTime bloodTypeUpdatedAt,
        BigDecimal height,
        BigDecimal weight,
        DonorStatus donorStatus,
        boolean isAvailableForMatching,
        LocalDate selfReportedLastDonationDate,
        DonationType selfReportedDonationType,
        LocalDate lastDonationDate,
        LocalDate nextEligibleDate,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {}