package com.example.blooddonation.dto;

import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.EventApprovalStatus;
import com.example.blooddonation.enums.EventStatus;

import java.time.LocalDateTime;
import java.util.List;

public record DonationEventResponse(
        Integer eventId,
        Integer medicalUnitId,
        List<Integer> locationIds,
        Integer createdByUserId,
        Integer createdByEmployeeId,
        Integer reviewedByEmployeeId,
        String eventName,
        String description,
        String bannerUrl,
        DonationType donationType,
        LocalDateTime startDateTime,
        LocalDateTime endDateTime,
        LocalDateTime registrationDeadline,
        long totalCapacity,
        EventApprovalStatus approvalStatus,
        EventStatus eventStatus,
        LocalDateTime reviewedAt,
        String reviewReason,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {}