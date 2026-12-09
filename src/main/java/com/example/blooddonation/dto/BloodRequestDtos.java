package com.example.blooddonation.dto;

import com.example.blooddonation.enums.BloodRequestStatus;
import com.example.blooddonation.enums.BloodTypeSource;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.MatchStatus;
import com.example.blooddonation.enums.MatchType;
import com.example.blooddonation.enums.PriorityLevel;
import com.example.blooddonation.enums.RequestCreatorType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class BloodRequestDtos {

    private BloodRequestDtos() {
    }

    public record CreateRequest(
            @Positive Integer citizenId,
            @NotNull @Positive Integer medicalUnitId,
            @NotBlank @Size(max = 10) String requestedBloodType,
            @NotNull DonationType donationType,
            @NotBlank @Size(max = 2000) String reason,
            @NotNull PriorityLevel priorityLevel,
            @NotNull LocalDateTime neededTime,
            @NotBlank @Size(max = 150) String contactName,
            @NotBlank @Size(max = 20) String contactPhone,
            @NotNull @Positive Integer requiredDonors,
            Boolean beneficiaryConsent
    ) {
    }

    public record RequestView(
            Integer requestId,
            Integer citizenId,
            Integer medicalUnitId,
            String medicalUnitName,
            String unitAddress,
            String requestedBloodType,
            DonationType donationType,
            String reason,
            PriorityLevel priorityLevel,
            LocalDateTime neededTime,
            BloodRequestStatus requestStatus,
            Integer requiredDonors,
            long completedDonors,
            long acceptedDonors,
            RequestCreatorType creatorType,
            Integer creatorEmployeeId,
            String contactName,
            String contactPhone,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record UnitOption(
            Integer medicalUnitId,
            String name,
            String address
    ) {
    }

    public record IdentityView(Integer citizenId) {
    }

    public record Candidate(
            Integer donorProfileId,
            String bloodTypeName,
            BloodTypeSource bloodTypeSource
    ) {
    }

    public record InviteRequest(
            @NotNull @Positive Integer donorProfileId,
            @Size(max = 2000) String notes
    ) {
    }

    public record ApplyRequest(
            @Size(max = 2000) String notes
    ) {
    }

    public record ResponseRequest(
            @NotNull Boolean accept,
            @Size(max = 2000) String reason
    ) {
    }

    public record CloseRequest(
            @NotBlank @Size(max = 2000) String reason
    ) {
    }

    public record MatchView(
            Integer matchId,
            Integer requestId,
            Integer donorProfileId,
            MatchType matchType,
            MatchStatus matchStatus,
            LocalDateTime matchDate,
            LocalDateTime respondedAt,
            LocalDateTime acceptedDate,
            LocalDateTime closedAt,
            String closeReason,
            String notes
    ) {
    }
}