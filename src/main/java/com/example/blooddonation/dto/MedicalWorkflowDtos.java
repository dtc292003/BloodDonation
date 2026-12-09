package com.example.blooddonation.dto;

import com.example.blooddonation.enums.BloodTestConclusion;
import com.example.blooddonation.enums.BloodTestResult;
import com.example.blooddonation.enums.DonationStatus;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.ScreeningConclusion;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class MedicalWorkflowDtos {

    private MedicalWorkflowDtos() {
    }

    public record ScreeningRequest(
            @NotNull @Positive Integer registrationId,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal screeningWeight,
            @Size(max = 30) String bloodPressure,
            @Positive Integer pulse,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal hemoglobin,
            @NotNull ScreeningConclusion conclusion,
            LocalDateTime validUntil,
            LocalDate deferralUntil,
            @Size(max = 2000) String notes
    ) {
    }

    public record ScreeningView(
            Integer screeningId,
            Integer registrationId,
            Integer matchId,
            Integer employeeId,
            LocalDateTime screeningDate,
            BigDecimal screeningWeight,
            String bloodPressure,
            Integer pulse,
            BigDecimal hemoglobin,
            ScreeningConclusion conclusion,
            LocalDateTime validUntil,
            LocalDate deferralUntil,
            String notes
    ) {
    }

    public record RegistrationQueueItem(
            Integer registrationId,
            Integer eventId,
            String eventName,
            Integer donorProfileId,
            Integer userId,
            String fullName,
            LocalDateTime checkedInAt,
            ScreeningView screening
    ) {
    }

    public record StartDonationRequest(
            @NotNull @Positive Integer screeningId,
            @Size(max = 2000) String notes
    ) {
    }

    public record FinishDonationRequest(
            @NotNull DonationStatus status,
            @PositiveOrZero Integer volumeMl,
            @Size(max = 30) String healthStatus,
            @Size(max = 2000) String abortReason,
            @Size(max = 2000) String notes
    ) {
    }

    public record DonationView(
            Integer donationId,
            Integer screeningId,
            Integer employeeId,
            Integer registrationId,
            Integer matchId,
            Integer donorProfileId,
            Integer userId,
            LocalDateTime donationDate,
            LocalDateTime finishedAt,
            DonationType donationType,
            Integer volumeMl,
            DonationStatus donationStatus,
            String healthStatus,
            String abortReason,
            String notes,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record DonationQueueItem(
            ScreeningView screening,
            Integer donorProfileId,
            Integer userId,
            String fullName,
            DonationView donation
    ) {
    }

    public record BloodTestRequest(
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal hemoglobin,
            @Size(max = 10) String testBloodType,
            @NotNull BloodTestResult hiv,
            @NotNull BloodTestResult hepatitisB,
            @NotNull BloodTestResult hepatitisC,
            @NotNull BloodTestResult syphilis,
            @NotNull BloodTestConclusion conclusion,
            @Size(max = 2000) String notes
    ) {
    }

    public record BloodTestView(
            Integer testId,
            Integer donationId,
            Integer employeeId,
            LocalDateTime testDate,
            BigDecimal hemoglobin,
            String testBloodType,
            BloodTestResult hiv,
            BloodTestResult hepatitisB,
            BloodTestResult hepatitisC,
            BloodTestResult syphilis,
            BloodTestConclusion conclusion,
            LocalDateTime publishedAt,
            String notes,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record TestQueueItem(
            DonationView donation,
            List<BloodTestView> tests
    ) {
    }
}